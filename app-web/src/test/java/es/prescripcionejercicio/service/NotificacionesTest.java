package es.prescripcionejercicio.service;

import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.KafkaException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;

import es.prescripcionejercicio.DatosPrueba;
import es.prescripcionejercicio.PruebaWebBase;
import es.prescripcionejercicio.entity.EmailEnvio;
import es.prescripcionejercicio.entity.EstadoEnvio;
import es.prescripcionejercicio.entity.EstadoRespuesta;
import es.prescripcionejercicio.entity.TipoNotificacion;
import es.prescripcionejercicio.model.EventoEmail;
import es.prescripcionejercicio.repository.EmailEnvioRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Recorrido de la notificación: registro PENDIENTE → evento Kafka → envío SMTP → respuesta del paciente. */
class NotificacionesTest extends PruebaWebBase {

    @Autowired
    private EmailEnvioService emailEnvioService;

    @Autowired
    private EmailKafkaConsumer emailKafkaConsumer;

    @Autowired
    private EmailEnvioRepository emailEnvioRepository;

    private EmailEnvio registrar(long processInstanceId) {
        when(emailKafkaProducer.publicar(any())).thenReturn(CompletableFuture.completedFuture(null));
        return emailEnvioService.registrarYPublicar(processInstanceId, DatosPrueba.evaluacionMedica(true));
    }

    private EmailEnvio recargar(EmailEnvio envio) {
        return emailEnvioRepository.findById(envio.getId()).orElseThrow();
    }

    @Test
    void registrarYPublicar_creaRegistroPendienteYPublicaElEvento() {
        EmailEnvio envio = registrar(101L);

        EmailEnvio guardado = recargar(envio);
        assertThat(guardado.getEstadoEnvio()).isEqualTo(EstadoEnvio.PENDIENTE);
        assertThat(guardado.getEstadoRespuesta()).isEqualTo(EstadoRespuesta.PENDIENTE_RESPUESTA);
        assertThat(guardado.getTokenRespuesta()).matches("[0-9a-f-]{36}");
        assertThat(guardado.getFechaCreacion()).isNotNull();
        assertThat(guardado.getEmailDestino()).isEqualTo("paciente@example.com");

        ArgumentCaptor<EventoEmail> evento = ArgumentCaptor.forClass(EventoEmail.class);
        verify(emailKafkaProducer).publicar(evento.capture());
        assertThat(evento.getValue()).isEqualTo(new EventoEmail("Lucía", "Martínez García",
                "paciente@example.com", guardado.getId(), guardado.getTokenRespuesta()));
    }

    @Test
    void consumidor_envioCorrecto_pasaAEnviado() {
        EmailEnvio envio = registrar(102L);

        emailKafkaConsumer.consumir(new EventoEmail("Lucía", "Martínez García", "paciente@example.com",
                envio.getId(), envio.getTokenRespuesta()));

        ArgumentCaptor<SimpleMailMessage> correo = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(javaMailSender).send(correo.capture());
        assertThat(correo.getValue().getTo()).containsExactly("paciente@example.com");
        assertThat(correo.getValue().getFrom()).isEqualTo("notificaciones@example.com");
        assertThat(correo.getValue().getText())
                .startsWith("Hola Lucía Martínez García,\nHas sido asignado una cita para revisión con fisioterapia.")
                .contains("Confirmar cita: http://localhost:9090/respuesta/confirmar?token=" + envio.getTokenRespuesta())
                .contains("Solicitar nueva cita: http://localhost:9090/respuesta/nueva-cita?token=" + envio.getTokenRespuesta())
                .contains("No podré acudir (cancelar la cita): http://localhost:9090/respuesta/cancelar?token="
                        + envio.getTokenRespuesta());

        EmailEnvio enviado = recargar(envio);
        assertThat(enviado.getEstadoEnvio()).isEqualTo(EstadoEnvio.ENVIADO);
        assertThat(enviado.getFechaEnvio()).isNotNull();
        assertThat(enviado.getErrorDetalle()).isNull();
    }

    @Test
    void consumidor_falloSmtp_cuentaElIntentoYRelanzaParaQueKafkaReintente() {
        EmailEnvio envio = registrar(103L);
        doThrow(new MailSendException("Authentication failed")).when(javaMailSender).send(any(SimpleMailMessage.class));
        EventoEmail evento = new EventoEmail("Lucía", "Martínez García", "paciente@example.com",
                envio.getId(), envio.getTokenRespuesta());

        assertThatThrownBy(() -> emailKafkaConsumer.consumir(evento)).isInstanceOf(MailSendException.class);

        EmailEnvio reintentando = recargar(envio);
        assertThat(reintentando.getEstadoEnvio()).isEqualTo(EstadoEnvio.PENDIENTE);
        assertThat(reintentando.getIntentos()).isEqualTo(1);
        assertThat(reintentando.getErrorDetalle()).contains("Authentication failed");

        // Agotados los reintentos, el recuperador la deja en ERROR antes de mandarla a emails.DLT
        new RecuperadorNotificaciones(emailEnvioService, null)
                .marcarAgotado(evento, new RuntimeException("Listener failed", new MailSendException("Authentication failed")));
        EmailEnvio fallida = recargar(envio);
        assertThat(fallida.getEstadoEnvio()).isEqualTo(EstadoEnvio.ERROR);
        assertThat(fallida.getErrorDetalle()).contains("emails.DLT").contains("Authentication failed");
        assertThat(fallida.getFechaEnvio()).isNull();
    }

    @Test
    void consumidor_esIdempotente_noReenviaLoYaEnviadoNiLoRevocado() {
        EmailEnvio enviado = registrar(109L);
        EventoEmail evento = new EventoEmail("Lucía", "Martínez García", "paciente@example.com",
                enviado.getId(), enviado.getTokenRespuesta());
        emailKafkaConsumer.consumir(evento);
        emailKafkaConsumer.consumir(evento);

        EmailEnvio revocado = registrar(110L);
        revocado.setRevocado(true);
        emailEnvioRepository.save(revocado);
        emailKafkaConsumer.consumir(new EventoEmail("Lucía", "Martínez García", "paciente@example.com",
                revocado.getId(), revocado.getTokenRespuesta()));

        verify(javaMailSender, times(1)).send(any(SimpleMailMessage.class));
        assertThat(recargar(revocado).getEstadoEnvio()).isEqualTo(EstadoEnvio.PENDIENTE);
    }

    @Test
    void reintentarFallidas_republicaHastaElMaximoDeIntentos() {
        when(emailKafkaProducer.publicar(any())).thenThrow(new KafkaException("Broker caído"));
        EmailEnvio envio = emailEnvioService.registrarYPublicar(111L, DatosPrueba.evaluacionMedica(true));
        assertThat(recargar(envio).getEstadoEnvio()).isEqualTo(EstadoEnvio.ERROR);

        // Kafka vuelve a estar disponible: la siguiente ronda la republica
        doReturn(CompletableFuture.completedFuture(null)).when(emailKafkaProducer).publicar(any());
        assertThat(emailEnvioService.reintentarFallidas(2)).isGreaterThanOrEqualTo(1);
        EmailEnvio republicada = recargar(envio);
        assertThat(republicada.getEstadoEnvio()).isEqualTo(EstadoEnvio.PENDIENTE);
        assertThat(republicada.getRepublicaciones()).isEqualTo(1);

        // Si vuelve a fallar y alcanza el máximo, ya no se republica
        republicada.setEstadoEnvio(EstadoEnvio.ERROR);
        republicada.setRepublicaciones(2);
        emailEnvioRepository.save(republicada);
        emailEnvioService.reintentarFallidas(2);
        assertThat(recargar(envio).getEstadoEnvio()).isEqualTo(EstadoEnvio.ERROR);
    }

    @Test
    void reintentarFallidas_noRepublicaEnlacesRevocadosNiCaducados() {
        when(emailKafkaProducer.publicar(any())).thenThrow(new KafkaException("Broker caído"));
        EmailEnvio revocada = emailEnvioService.registrarYPublicar(112L, DatosPrueba.evaluacionMedica(true));
        EmailEnvio caducada = emailEnvioService.registrarYPublicar(113L, DatosPrueba.evaluacionMedica(true));
        revocada = recargar(revocada);
        revocada.setRevocado(true);
        emailEnvioRepository.save(revocada);
        caducada = recargar(caducada);
        caducada.setFechaExpiracion(java.time.LocalDateTime.now().minusMinutes(1));
        emailEnvioRepository.save(caducada);

        doReturn(CompletableFuture.completedFuture(null)).when(emailKafkaProducer).publicar(any());
        emailEnvioService.reintentarFallidas(5);

        assertThat(recargar(revocada).getEstadoEnvio()).isEqualTo(EstadoEnvio.ERROR);
        assertThat(recargar(caducada).getEstadoEnvio()).isEqualTo(EstadoEnvio.ERROR);
        assertThat(recargar(caducada).getRepublicaciones()).isZero();
    }

    @Test
    void correoDelResumen_llevaElEnlaceYNoCuentaComoCita() throws Exception {
        EmailEnvio cita = registrar(120L);
        mockMvc.perform(get("/respuesta/confirmar").param("token", cita.getTokenRespuesta()))
                .andExpect(status().isOk());

        String tokenResumen = "0b6f1c1e-2a1d-4f7e-9c55-6a1f3b2c9d10";
        EmailEnvio resumen = emailEnvioService.notificarResumen(120L, DatosPrueba.evaluacionMedica(true), tokenResumen);
        assertThat(resumen.getTipo()).isEqualTo(TipoNotificacion.RESUMEN);

        // El correo del resumen no altera la cita confirmada ni la última notificación de cita
        assertThat(emailEnvioService.pacienteHaConfirmado(120L)).isTrue();
        assertThat(emailEnvioService.ultimaNotificacion(120L).orElseThrow().getId()).isEqualTo(cita.getId());

        emailKafkaConsumer.consumir(new EventoEmail("Lucía", "Martínez García", "paciente@example.com",
                resumen.getId(), resumen.getTokenRespuesta()));
        ArgumentCaptor<SimpleMailMessage> correo = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(javaMailSender).send(correo.capture());
        assertThat(correo.getValue().getSubject()).isEqualTo("Tu plan de entrenamiento está disponible");
        assertThat(correo.getValue().getText())
                .startsWith("Hola Lucía Martínez García,\nTu fisioterapeuta ha publicado tu plan de entrenamiento")
                .contains("http://localhost:9090/entrenamiento/resumen/" + tokenResumen)
                .doesNotContain("/respuesta/");
        assertThat(recargar(resumen).getEstadoEnvio()).isEqualTo(EstadoEnvio.ENVIADO);

        // Su token interno no sirve para responder a una cita
        mockMvc.perform(get("/respuesta/nueva-cita").param("token", resumen.getTokenRespuesta()))
                .andExpect(status().isNotFound());
        assertThat(recargar(resumen).getEstadoRespuesta()).isEqualTo(EstadoRespuesta.PENDIENTE_RESPUESTA);
    }

    @Test
    void registrosAntiguosSinTipo_seTratanComoCitas() {
        EmailEnvio antiguo = registrar(121L);
        antiguo.setTipo(null);
        emailEnvioRepository.save(antiguo);

        assertThat(recargar(antiguo).getTipo()).isEqualTo(TipoNotificacion.CITA);
        assertThat(emailEnvioService.ultimaNotificacion(121L)).isPresent();
    }

    @Test
    void falloAlPublicarEnKafka_pasaAErrorSinLanzarExcepcion() {
        when(emailKafkaProducer.publicar(any()))
                .thenReturn(CompletableFuture.failedFuture(new KafkaException("Broker no disponible")));

        EmailEnvio envio = emailEnvioService.registrarYPublicar(104L, DatosPrueba.evaluacionMedica(true));

        EmailEnvio fallido = recargar(envio);
        assertThat(fallido.getEstadoEnvio()).isEqualTo(EstadoEnvio.ERROR);
        assertThat(fallido.getErrorDetalle()).contains("Broker no disponible");
    }

    @Test
    void falloSincronoDelProductor_tambienQuedaEnError() {
        when(emailKafkaProducer.publicar(any())).thenThrow(new KafkaException("Timeout esperando metadatos"));

        EmailEnvio envio = emailEnvioService.registrarYPublicar(105L, DatosPrueba.evaluacionMedica(true));

        assertThat(recargar(envio).getEstadoEnvio()).isEqualTo(EstadoEnvio.ERROR);
    }

    @Test
    void confirmarCita_porToken_sinLogin() throws Exception {
        EmailEnvio envio = registrar(106L);

        mockMvc.perform(get("/respuesta/confirmar").param("token", envio.getTokenRespuesta()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Cita confirmada")));

        EmailEnvio confirmado = recargar(envio);
        assertThat(confirmado.getEstadoRespuesta()).isEqualTo(EstadoRespuesta.CONFIRMADO);
        assertThat(confirmado.getFechaRespuesta()).isNotNull();
        assertThat(emailEnvioService.pacienteHaConfirmado(106L)).isTrue();
    }

    @Test
    void solicitarNuevaCita_registraLaRespuestaYAvisaDeLaNuevaPropuesta() throws Exception {
        EmailEnvio envio = registrar(107L);

        mockMvc.perform(get("/respuesta/nueva-cita").param("token", envio.getTokenRespuesta()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Solicitud de nueva cita registrada")))
                .andExpect(content().string(containsString("Recibirás un correo con una nueva propuesta de fecha")));

        assertThat(recargar(envio).getEstadoRespuesta()).isEqualTo(EstadoRespuesta.SOLICITA_NUEVA_CITA);
        assertThat(emailEnvioService.pacienteHaConfirmado(107L)).isFalse();
    }

    @Test
    void tokenNoValido_muestraMensajeY404() throws Exception {
        mockMvc.perform(get("/respuesta/confirmar").param("token", "no-existe"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("Enlace no válido")));
        mockMvc.perform(get("/respuesta/nueva-cita"))
                .andExpect(status().isNotFound());
    }

    @Test
    void pacienteHaConfirmado_dependeSoloDeLaUltimaNotificacion() throws Exception {
        EmailEnvio primera = registrar(108L);
        mockMvc.perform(get("/respuesta/confirmar").param("token", primera.getTokenRespuesta()));
        assertThat(emailEnvioService.pacienteHaConfirmado(108L)).isTrue();

        EmailEnvio segunda = registrar(108L);
        assertThat(segunda.getFechaCreacion()).isAfterOrEqualTo(primera.getFechaCreacion());
        assertThat(emailEnvioService.pacienteHaConfirmado(108L)).isFalse();

        assertThat(emailEnvioService.pacienteHaConfirmado(999L)).isFalse();
    }
}

package es.prescripcionejercicio.web;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import jakarta.mail.internet.MimeMessage;

import es.prescripcionejercicio.kie.KieException;
import es.prescripcionejercicio.CorreosPrueba;
import es.prescripcionejercicio.DatosPrueba;
import es.prescripcionejercicio.PruebaWebBase;
import es.prescripcionejercicio.ReprogramacionCita;
import es.prescripcionejercicio.entity.EmailEnvio;
import es.prescripcionejercicio.entity.EstadoEnvio;
import es.prescripcionejercicio.entity.EstadoRespuesta;
import es.prescripcionejercicio.model.EventoEmail;
import es.prescripcionejercicio.repository.EmailEnvioRepository;
import es.prescripcionejercicio.service.EmailEnvioService;
import es.prescripcionejercicio.service.EmailKafkaConsumer;
import es.prescripcionejercicio.service.ReprogramacionService;

import static es.prescripcionejercicio.DatosPrueba.instancia;
import static es.prescripcionejercicio.DatosPrueba.resumen;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Mejora 13.4: subproceso de reprogramación (señal al proceso, tarea de fisio1, nueva propuesta al paciente). */
class ReprogramacionCitaTest extends PruebaWebBase {

    private static final String SENAL = ReprogramacionService.SENAL_NUEVA_CITA;

    @Autowired
    private EmailEnvioService emailEnvioService;

    @Autowired
    private EmailEnvioRepository emailEnvioRepository;

    @Autowired
    private ReprogramacionService reprogramacionService;

    @Autowired
    private EmailKafkaConsumer emailKafkaConsumer;

    private EmailEnvio notificar(long processInstanceId) {
        when(emailKafkaProducer.publicar(any())).thenReturn(CompletableFuture.completedFuture(null));
        return emailEnvioService.registrarYPublicar(processInstanceId, DatosPrueba.evaluacionMedica(true));
    }

    private EmailEnvio pedirNuevaCita(long processInstanceId) throws Exception {
        EmailEnvio envio = notificar(processInstanceId);
        mockMvc.perform(get("/respuesta/nueva-cita").param("token", envio.getTokenRespuesta()))
                .andExpect(status().isOk());
        return recargar(envio);
    }

    private EmailEnvio recargar(EmailEnvio envio) {
        return emailEnvioRepository.findById(envio.getId()).orElseThrow();
    }

    private void prepararTarea(long tarea, long processInstanceId, String propietario) {
        when(clienteKie.tarea(tarea))
                .thenReturn(instancia(tarea, "ReprogramarCita", "Reprogramar cita",
                        propietario == null ? "Ready" : "InProgress", processInstanceId, propietario));
        when(clienteKie.variables(processInstanceId))
                .thenReturn(Map.of("evaluacionMedica", DatosPrueba.evaluacionMedica(true)));
    }

    private static String dentroDeUnaSemana() {
        return LocalDateTime.now().plusDays(7).withHour(10).withMinute(30).truncatedTo(ChronoUnit.MINUTES).toString();
    }

    @Test
    void solicitudDeNuevaCita_enviaLaSenalAlProcesoUnaSolaVez() throws Exception {
        EmailEnvio envio = pedirNuevaCita(401L);

        // Repetir el clic (misma respuesta) no abre una segunda reprogramación
        mockMvc.perform(get("/respuesta/nueva-cita").param("token", envio.getTokenRespuesta()))
                .andExpect(status().isOk());

        verify(clienteKie, times(1)).enviarSenal(401L, SENAL);
        assertThat(recargar(envio).getFechaSenal()).isNotNull();
    }

    @Test
    void confirmarLaCita_noEnviaNingunaSenal() throws Exception {
        EmailEnvio envio = notificar(405L);

        mockMvc.perform(get("/respuesta/confirmar").param("token", envio.getTokenRespuesta()))
                .andExpect(status().isOk());

        verify(clienteKie, never()).enviarSenal(anyLong(), anyString());
        assertThat(recargar(envio).getFechaSenal()).isNull();
    }

    @Test
    void siKieServerNoResponde_laSenalQuedaPendienteYSeReintenta() throws Exception {
        doThrow(new KieException("KIE Server no disponible")).doNothing()
                .when(clienteKie).enviarSenal(402L, SENAL);

        EmailEnvio envio = pedirNuevaCita(402L);
        assertThat(envio.getEstadoRespuesta()).isEqualTo(EstadoRespuesta.SOLICITA_NUEVA_CITA);
        assertThat(envio.getFechaSenal()).isNull();

        assertThat(reprogramacionService.reintentarPendientes()).isGreaterThanOrEqualTo(1);
        assertThat(recargar(envio).getFechaSenal()).isNotNull();
        verify(clienteKie, times(2)).enviarSenal(402L, SENAL);

        // Ya entregada: el siguiente reintento no la repite
        reprogramacionService.reintentarPendientes();
        verify(clienteKie, times(2)).enviarSenal(402L, SENAL);
    }

    @Test
    void fisio1VeLaTareaYElFormularioConLaSolicitudDelPaciente() throws Exception {
        pedirNuevaCita(403L);
        when(clienteKie.tareasPotenciales("fisio1", 0, 50))
                .thenReturn(List.of(resumen(31L, "Reprogramar cita", "Ready", 403L)));
        prepararTarea(31L, 403L, null);

        mockMvc.perform(get("/tasks").with(user("fisio1").roles("FISIO1")))
                .andExpect(status().isOk())
                .andExpect(content().string(allOf(
                        containsString("Citas pendientes de reprogramar"),
                        containsString("/fisio1/tasks/31"),
                        containsString("Proponer nueva fecha"))));

        mockMvc.perform(get("/fisio1/tasks/31").with(user("fisio1").roles("FISIO1")))
                .andExpect(status().isOk())
                .andExpect(content().string(allOf(
                        containsString("El paciente pide otra fecha"),
                        containsString("paciente@example.com"),
                        containsString("Cita inicial (sin fecha concreta)"),
                        containsString("type=\"datetime-local\""),
                        containsString("Enviar nueva propuesta"))));
        verify(clienteKie).reclamar(31L, "fisio1");
        verify(clienteKie).iniciar(31L, "fisio1");

        when(clienteKie.tareasPotenciales("admin", 0, 50)).thenReturn(List.of());
        mockMvc.perform(get("/tasks").with(user("admin").roles("ADMIN")))
                .andExpect(content().string(containsString("No hay citas pendientes de reprogramar.")));
    }

    @Test
    void enviarPropuesta_completaLaTareaRevocaElEnlaceAnteriorYNotificaLaNuevaFecha() throws Exception {
        EmailEnvio anterior = pedirNuevaCita(404L);
        prepararTarea(32L, 404L, "fisio1");
        String fecha = dentroDeUnaSemana();

        mockMvc.perform(post("/fisio1/tasks/32/reprogramar-cita").with(csrf()).with(user("fisio1").roles("FISIO1"))
                        .param("fechaCita", fecha)
                        .param("observaciones", "  Acudir con ropa cómoda  "))
                .andExpect(redirectedUrl("/tasks"))
                .andExpect(flash().attribute("mensaje", containsString("Cita reprogramada")));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> salida = ArgumentCaptor.forClass(Map.class);
        InOrder orden = inOrder(clienteKie, emailKafkaProducer);
        orden.verify(clienteKie).completar(eq(32L), eq("fisio1"), salida.capture());
        ReprogramacionCita propuesta = (ReprogramacionCita) salida.getValue().get("reprogramacionCita");
        assertThat(propuesta.getFechaCita()).isEqualTo(fecha);
        assertThat(propuesta.getObservaciones()).isEqualTo("Acudir con ropa cómoda");

        EmailEnvio nueva = emailEnvioService.ultimaNotificacion(404L).orElseThrow();
        assertThat(nueva.getId()).isNotEqualTo(anterior.getId());
        assertThat(nueva.getFechaCita()).isEqualTo(LocalDateTime.parse(fecha));
        assertThat(nueva.getObservacionesCita()).isEqualTo("Acudir con ropa cómoda");
        assertThat(nueva.getEstadoRespuesta()).isEqualTo(EstadoRespuesta.PENDIENTE_RESPUESTA);
        assertThat(nueva.getTokenRespuesta()).isNotEqualTo(anterior.getTokenRespuesta());
        assertThat(recargar(anterior).isRevocado()).isTrue();
        orden.verify(emailKafkaProducer).publicar(new EventoEmail("Lucía", "Martínez García", "paciente@example.com",
                nueva.getId(), nueva.getTokenRespuesta()));

        // El enlace anterior ya no vale; con el nuevo se confirma y se desbloquea la evaluación física
        mockMvc.perform(get("/respuesta/confirmar").param("token", anterior.getTokenRespuesta()))
                .andExpect(status().isGone())
                .andExpect(content().string(containsString("Enlace sustituido")));
        assertThat(emailEnvioService.pacienteHaConfirmado(404L)).isFalse();
        mockMvc.perform(get("/respuesta/confirmar").param("token", nueva.getTokenRespuesta()))
                .andExpect(status().isOk());
        assertThat(emailEnvioService.pacienteHaConfirmado(404L)).isTrue();
    }

    @Test
    void elCorreoReprogramadoIncluyeLaFechaLasObservacionesYElArchivoDeCalendario() throws Exception {
        when(emailKafkaProducer.publicar(any())).thenReturn(CompletableFuture.completedFuture(null));
        emailEnvioService.registrarYPublicar(406L, DatosPrueba.evaluacionMedica(true));
        EmailEnvio envio = emailEnvioService.reprogramar(406L, DatosPrueba.evaluacionMedica(true),
                LocalDateTime.of(2030, 5, 14, 10, 30), "Acudir con ropa cómoda");

        emailKafkaConsumer.consumir(new EventoEmail("Lucía", "Martínez García", "paciente@example.com",
                envio.getId(), envio.getTokenRespuesta()));

        ArgumentCaptor<MimeMessage> correo = ArgumentCaptor.forClass(MimeMessage.class);
        verify(javaMailSender).send(correo.capture());
        assertThat(correo.getValue().getSubject()).isEqualTo("Nueva propuesta de cita de revisión con fisioterapia");
        // Segunda propuesta de la instancia: mismo UID y SEQUENCE 1, que sustituye a la anterior en el calendario
        assertThat(CorreosPrueba.adjuntos(correo.getValue()).get("cita.ics")[1])
                .contains("UID:cita-406@prescripcion-ejercicio", "SEQUENCE:1", "DTSTART:20300514T083000Z");
        assertThat(CorreosPrueba.texto(correo.getValue()))
                .startsWith("Hola Lucía Martínez García,\nAtendiendo a tu solicitud, te proponemos una nueva cita "
                        + "para revisión con fisioterapia el 14/05/2030 a las 10:30.\n"
                        + "Observaciones del centro: Acudir con ropa cómoda\n")
                .contains("Confirmar cita: http://localhost:9090/respuesta/confirmar?token=" + envio.getTokenRespuesta());
        assertThat(recargar(envio).getEstadoEnvio()).isEqualTo(EstadoEnvio.ENVIADO);
    }

    @Test
    void fechaPasadaVaciaOMalFormada_vuelveAlFormularioSinCompletar() throws Exception {
        pedirNuevaCita(407L);
        prepararTarea(33L, 407L, "fisio1");

        mockMvc.perform(post("/fisio1/tasks/33/reprogramar-cita").with(csrf()).with(user("fisio1").roles("FISIO1"))
                        .param("fechaCita", "2020-01-01T10:00"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("La nueva cita debe ser posterior al momento actual.")));
        for (String valor : new String[] {"", "no-es-una-fecha"}) {
            mockMvc.perform(post("/fisio1/tasks/33/reprogramar-cita").with(csrf()).with(user("fisio1").roles("FISIO1"))
                            .param("fechaCita", valor))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Indica la fecha y la hora de la nueva cita.")));
        }

        verify(clienteKie, never()).completar(anyLong(), anyString(), anyMap());
        assertThat(emailEnvioService.ultimaNotificacion(407L).orElseThrow().isRevocado()).isFalse();
    }

    @Test
    void sinSenalPendienteNiRespuesta_noSeEnviaNada() {
        doNothing().when(clienteKie).enviarSenal(anyLong(), anyString());
        EmailEnvio envio = notificar(408L);

        assertThat(reprogramacionService.solicitar(recargar(envio))).isFalse();
        verify(clienteKie, never()).enviarSenal(408L, SENAL);
    }
}

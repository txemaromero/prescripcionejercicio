package es.prescripcionejercicio.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.PruebaWebBase;
import es.prescripcionejercicio.entity.EmailEnvio;
import es.prescripcionejercicio.kie.ResumenTarea;
import es.prescripcionejercicio.entity.EstadoEnvio;
import es.prescripcionejercicio.entity.EstadoRespuesta;
import es.prescripcionejercicio.model.EventoEmail;
import es.prescripcionejercicio.repository.EmailEnvioRepository;
import es.prescripcionejercicio.repository.EventoAuditoriaRepository;

/**
 * Mejora 9: mensajes de los temporizadores del proceso (CloudEvents que KIE Server publica en Kafka): recordatorio de
 * cita y aviso de tareas vencidas.
 */
@Transactional
class TemporizadoresProcesoTest extends PruebaWebBase {

    @Autowired
    private EventosProcesoConsumer consumidor;

    @Autowired
    private EmailKafkaConsumer emailKafkaConsumer;

    @Autowired
    private EmailEnvioRepository notificaciones;

    @Autowired
    private EventoAuditoriaRepository auditoria;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void productor() {
        when(emailKafkaProducer.publicar(any())).thenReturn(CompletableFuture.completedFuture(null));
    }

    /** Mensaje con el formato de la extensión de Kafka de KIE Server. */
    private static String cloudEvent(long instancia) {
        return "{\"specversion\":\"1.0\",\"time\":\"2026-12-01T10:00:00.000+0000\",\"id\":\"" + UUID.randomUUID()
                + "\",\"type\":\"empty\",\"source\":\"/process/exercise-prescription.PrescripcionEjercicio/"
                + instancia + "\"}";
    }

    @Test
    void laInstanciaSaleDelSourceDelCloudEvent() {
        assertThat(consumidor.instancia(cloudEvent(321))).isEqualTo(321L);
        assertThat(consumidor.instancia("{\"source\":\"/otra/cosa\"}")).isNull();
        assertThat(consumidor.instancia("no es json")).isNull();
    }

    @Test
    void recordatorio_reenviaLaInvitacionPendienteConSusMismosEnlaces() {
        EmailEnvio envio = invitacion(8101L, EstadoRespuesta.PENDIENTE_RESPUESTA, 48);

        consumidor.recordatorioCita(cloudEvent(8101));

        ArgumentCaptor<EventoEmail> evento = ArgumentCaptor.forClass(EventoEmail.class);
        verify(emailKafkaProducer).publicar(evento.capture());
        assertThat(evento.getValue().esRecordatorio()).isTrue();
        assertThat(evento.getValue().emailEnvioId()).isEqualTo(envio.getId());
        assertThat(evento.getValue().tokenRespuesta()).isEqualTo(envio.getTokenRespuesta());
        assertThat(auditoria.findByAccionOrderByIdDesc(EventosProcesoConsumer.ACCION_RECORDATORIO)).first()
                .satisfies(e -> assertThat(e.getProcessInstanceId()).isEqualTo(8101L));
    }

    @Test
    void recordatorio_noSeEnviaSiYaRespondioSiEsRecienteOSiLosEnlacesNoValen() {
        invitacion(8201L, EstadoRespuesta.CONFIRMADO, 48);
        invitacion(8202L, EstadoRespuesta.PENDIENTE_RESPUESTA, 2);
        EmailEnvio revocada = invitacion(8203L, EstadoRespuesta.PENDIENTE_RESPUESTA, 48);
        revocada.setRevocado(true);
        notificaciones.saveAndFlush(revocada);

        consumidor.recordatorioCita(cloudEvent(8201));
        consumidor.recordatorioCita(cloudEvent(8202));
        consumidor.recordatorioCita(cloudEvent(8203));
        consumidor.recordatorioCita(cloudEvent(8299));   // sin notificaciones

        verify(emailKafkaProducer, never()).publicar(any());
    }

    @Test
    void elCorreoDeRecordatorioLlevaLosMismosEnlacesYSeCuenta() {
        EmailEnvio envio = invitacion(8301L, EstadoRespuesta.PENDIENTE_RESPUESTA, 48);

        emailKafkaConsumer.consumir(new EventoEmail("Lucía", "Martínez García", "paciente@example.com", envio.getId(),
                envio.getTokenRespuesta(), true));

        ArgumentCaptor<SimpleMailMessage> correo = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(javaMailSender).send(correo.capture());
        assertThat(correo.getValue().getSubject()).isEqualTo(EmailService.ASUNTO_RECORDATORIO);
        assertThat(correo.getValue().getText()).contains("aún no has respondido")
                .contains("/respuesta/confirmar?token=" + envio.getTokenRespuesta());
        EmailEnvio guardada = notificaciones.findById(envio.getId()).orElseThrow();
        assertThat(guardada.getRecordatorios()).isEqualTo(1);
        // La invitación sigue enviada (el recordatorio no la cambia)
        assertThat(guardada.getEstadoEnvio()).isEqualTo(EstadoEnvio.ENVIADO);
    }

    @Test
    void siElPacienteRespondioAntesDeConsumirseElRecordatorioNoSeEnvia() {
        EmailEnvio envio = invitacion(8401L, EstadoRespuesta.CONFIRMADO, 48);

        emailKafkaConsumer.consumir(new EventoEmail("Lucía", "Martínez García", "paciente@example.com", envio.getId(),
                envio.getTokenRespuesta(), true));

        verify(javaMailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void tareaVencida_registraYAvisaSoloDeLasTareasFueraDePlazo() {
        ResumenTarea vencida = tarea(51L, "Prescripción física", "fisio1", 6);
        ResumenTarea reciente = tarea(52L, "Reprogramar cita", null, 0);
        when(clienteKie.tareasDeInstancia(eq(8501L), anyList(), anyInt(), anyInt()))
                .thenReturn(List.of(vencida, reciente));
        when(clienteKie.variable(8501L, "plazoTareaVencida")).thenReturn("P5D");

        consumidor.tareaVencida(cloudEvent(8501));

        assertThat(auditoria.findTop200ByAccionOrderByFechaDescIdDesc(TareasVencidasService.ACCION))
                .filteredOn(e -> Long.valueOf(8501L).equals(e.getProcessInstanceId()))
                .singleElement()
                .satisfies(e -> assertThat(e.getDetalle()).contains("Prescripción física").contains("asignada a fisio1"));
        ArgumentCaptor<SimpleMailMessage> correo = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(javaMailSender).send(correo.capture());
        assertThat(correo.getValue().getTo()).containsExactly("admin@example.com");
        assertThat(correo.getValue().getText()).contains("Prescripción física").doesNotContain("Reprogramar cita");
    }

    @Test
    void elAdministradorFiltraLaAuditoriaPorTareasVencidas() throws Exception {
        when(clienteKie.tareasDeInstancia(eq(8601L), anyList(), anyInt(), anyInt()))
                .thenReturn(List.of(tarea(61L, "Diseño de entrenamiento", "fisio2", 9)));
        consumidor.tareaVencida(cloudEvent(8601));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/admin/auditoria")
                        .param("accion", TareasVencidasService.ACCION)
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                                .user("admin").roles("ADMIN")))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.containsString("Diseño de entrenamiento")))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("LOGIN ·"))));
    }

    private EmailEnvio invitacion(long processInstanceId, EstadoRespuesta respuesta, int horasDesdeElEnvio) {
        EmailEnvio envio = new EmailEnvio();
        envio.setProcessInstanceId(processInstanceId);
        envio.setNombrePaciente("Lucía");
        envio.setApellidosPaciente("Martínez García");
        envio.setEmailDestino("paciente@example.com");
        envio.setEstadoEnvio(EstadoEnvio.ENVIADO);
        envio.setEstadoRespuesta(respuesta);
        envio.setTokenRespuesta(UUID.randomUUID().toString());
        LocalDateTime enviada = LocalDateTime.now().minusHours(horasDesdeElEnvio);
        envio.setFechaCreacion(enviada.minusMinutes(1));
        envio.setFechaEnvio(enviada);
        envio.setFechaExpiracion(enviada.plusDays(7));
        return notificaciones.saveAndFlush(envio);
    }

    private static ResumenTarea tarea(long id, String nombre, String propietario, int diasDesdeSuCreacion) {
        return new ResumenTarea(id, nombre, "Reserved", 0L, LocalDateTime.now().minusDays(diasDesdeSuCreacion),
                propietario);
    }
}

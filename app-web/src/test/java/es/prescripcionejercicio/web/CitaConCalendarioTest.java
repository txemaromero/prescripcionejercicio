package es.prescripcionejercicio.web;

import static es.prescripcionejercicio.DatosPrueba.instancia;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.CompletableFuture;

import jakarta.mail.internet.MimeMessage;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;

import es.prescripcionejercicio.CorreosPrueba;
import es.prescripcionejercicio.DatosPrueba;
import es.prescripcionejercicio.EvaluacionMedica;
import es.prescripcionejercicio.PruebaWebBase;
import es.prescripcionejercicio.entity.EmailEnvio;
import es.prescripcionejercicio.model.CitaEmailRequest;
import es.prescripcionejercicio.model.EventoEmail;
import es.prescripcionejercicio.repository.EmailEnvioRepository;
import es.prescripcionejercicio.service.CalendarioCitas;
import es.prescripcionejercicio.service.EmailEnvioService;
import es.prescripcionejercicio.service.EmailKafkaConsumer;

/** Mejora 11: fecha de la cita en la evaluación médica y archivo de calendario (.ics) de la cita. */
class CitaConCalendarioTest extends PruebaWebBase {

    @Autowired
    private CalendarioCitas calendario;

    @Autowired
    private EmailEnvioService emailEnvioService;

    @Autowired
    private EmailKafkaConsumer emailKafkaConsumer;

    @Autowired
    private EmailEnvioRepository emailEnvioRepository;

    private static String ics(byte[] contenido) {
        return new String(contenido, StandardCharsets.UTF_8);
    }

    private static CitaEmailRequest cita(LocalDateTime fecha, String observaciones, int secuencia) {
        return new CitaEmailRequest(1L, 77L, "Lucía", "Martínez García", "paciente@example.com",
                "8bf660bd-1d7f-4f6e-9a39-2f6d3c1b0a11", fecha, observaciones, secuencia);
    }

    @Test
    void elArchivoCumpleElFormatoICalendar() {
        String ics = ics(calendario.generar(cita(LocalDateTime.of(2030, 12, 10, 10, 30),
                "Traer ropa cómoda; también toalla, por favor", 2)));

        assertThat(ics).startsWith("BEGIN:VCALENDAR\r\nVERSION:2.0\r\n").endsWith("END:VCALENDAR\r\n")
                .contains("UID:cita-77@prescripcion-ejercicio\r\n", "SEQUENCE:2\r\n", "METHOD:PUBLISH\r\n",
                        // Hora de Madrid en invierno (UTC+1) y 45 minutos de duración
                        "DTSTART:20301210T093000Z\r\n", "DTEND:20301210T101500Z\r\n",
                        "SUMMARY:Revisión con fisioterapia\r\n", "LOCATION:Unidad de fisioterapia\r\n");
        // Líneas plegadas a 75 octetos y texto escapado (; , y saltos de línea)
        assertThat(ics.split("\r\n")).allSatisfy(linea ->
                assertThat(linea.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(75));
        assertThat(ics.replace("\r\n ", "")).contains(
                "DESCRIPTION:Observaciones del centro: Traer ropa cómoda\\; también toalla\\, por favor\\nConfirmar")
                .contains("/respuesta/cancelar?token=8bf660bd-1d7f-4f6e-9a39-2f6d3c1b0a11");
    }

    @Test
    void enVeranoLaHoraSeConvierteConSuDesfase() {
        assertThat(ics(calendario.generar(cita(LocalDateTime.of(2030, 7, 1, 10, 0), null, 0))))
                .contains("DTSTART:20300701T080000Z\r\n", "SEQUENCE:0\r\n");
    }

    @Test
    void laFechaDeLaEvaluacionMedicaLlegaALaInvitacionConSuArchivoDeCalendario() throws Exception {
        when(clienteKie.tarea(61L))
                .thenReturn(instancia(61, "EvaluacionMedica", "Evaluación médica", "InProgress", 6101L));
        when(emailKafkaProducer.publicar(any())).thenReturn(CompletableFuture.completedFuture(null));
        LocalDateTime fecha = LocalDateTime.now().plusDays(5).withHour(9).withMinute(30).truncatedTo(ChronoUnit.MINUTES);

        mockMvc.perform(post("/medico/tasks/61/evaluacion-medica").with(csrf()).with(user("medico").roles("MEDICO"))
                        .param("nombre", "Lucía").param("apellidos", "Martínez García")
                        .param("email", "paciente@example.com").param("necesitaRevisionFisio", "true")
                        .param("fechaCitaFisio", fecha.toString()))
                .andExpect(redirectedUrl("/tasks"));

        EmailEnvio envio = emailEnvioService.ultimaNotificacion(6101L).orElseThrow();
        assertThat(envio.getFechaCita()).isEqualTo(fecha);
        emailKafkaConsumer.consumir(new EventoEmail("Lucía", "Martínez García", "paciente@example.com", envio.getId(),
                envio.getTokenRespuesta()));

        ArgumentCaptor<MimeMessage> correo = ArgumentCaptor.forClass(MimeMessage.class);
        verify(javaMailSender).send(correo.capture());
        assertThat(correo.getValue().getSubject()).isEqualTo("Cita de revisión con fisioterapia");
        assertThat(CorreosPrueba.texto(correo.getValue()))
                .contains("Has sido asignado una cita para revisión con fisioterapia el "
                        + fecha.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy 'a las' HH:mm")))
                .contains("cita.ics");
        String[] adjunto = CorreosPrueba.adjuntos(correo.getValue()).get("cita.ics");
        assertThat(adjunto[0]).startsWith("text/calendar");
        assertThat(adjunto[1]).contains("UID:cita-6101@prescripcion-ejercicio", "SEQUENCE:0");
    }

    @Test
    void sinFechaLaInvitacionSigueSiendoTextoSinAdjunto() throws Exception {
        when(emailKafkaProducer.publicar(any())).thenReturn(CompletableFuture.completedFuture(null));
        EmailEnvio envio = emailEnvioService.registrarYPublicar(6201L, DatosPrueba.evaluacionMedica(true));

        emailKafkaConsumer.consumir(new EventoEmail("Lucía", "Martínez García", "paciente@example.com", envio.getId(),
                envio.getTokenRespuesta()));

        verify(javaMailSender, never()).createMimeMessage();
        mockMvc.perform(get("/respuesta/cita.ics").param("token", envio.getTokenRespuesta()))
                .andExpect(status().isNotFound());
    }

    @Test
    void unaFechaPasadaOMalFormadaNoCompletaLaEvaluacion() throws Exception {
        when(clienteKie.tarea(62L))
                .thenReturn(instancia(62, "EvaluacionMedica", "Evaluación médica", "InProgress", 6301L));

        mockMvc.perform(post("/medico/tasks/62/evaluacion-medica").with(csrf()).with(user("medico").roles("MEDICO"))
                        .param("nombre", "Lucía").param("apellidos", "Martínez García")
                        .param("email", "paciente@example.com").param("necesitaRevisionFisio", "true")
                        .param("fechaCitaFisio", "2020-01-01T10:00"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("La cita con fisioterapia debe ser posterior al momento actual.")));
        mockMvc.perform(post("/medico/tasks/62/evaluacion-medica").with(csrf()).with(user("medico").roles("MEDICO"))
                        .param("nombre", "Lucía").param("apellidos", "Martínez García")
                        .param("email", "paciente@example.com").param("necesitaRevisionFisio", "true")
                        .param("fechaCitaFisio", "mañana"))
                .andExpect(content().string(containsString("La fecha de la cita con fisioterapia no es válida.")));
        verify(clienteKie, never()).completar(anyLong(), anyString(), any());
    }

    @Test
    void sinRevisionFisioLaFechaSeDescarta() throws Exception {
        when(clienteKie.tarea(63L))
                .thenReturn(instancia(63, "EvaluacionMedica", "Evaluación médica", "InProgress", 6401L));

        mockMvc.perform(post("/medico/tasks/63/evaluacion-medica").with(csrf()).with(user("medico").roles("MEDICO"))
                        .param("nombre", "Lucía").param("apellidos", "Martínez García")
                        .param("email", "paciente@example.com").param("fechaCitaFisio", "2020-01-01T10:00"))
                .andExpect(redirectedUrl("/tasks"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<java.util.Map<String, Object>> salida = ArgumentCaptor.forClass(java.util.Map.class);
        verify(clienteKie).completar(org.mockito.ArgumentMatchers.eq(63L), org.mockito.ArgumentMatchers.eq("medico"), salida.capture());
        assertThat(((EvaluacionMedica) salida.getValue().get("evaluacionMedica")).getFechaCitaFisio()).isNull();
    }

    @Test
    void elPacienteDescargaElArchivoYLoVeTrasConfirmar() throws Exception {
        when(emailKafkaProducer.publicar(any())).thenReturn(CompletableFuture.completedFuture(null));
        EvaluacionMedica medica = DatosPrueba.evaluacionMedica(true);
        medica.setFechaCitaFisio(LocalDateTime.now().plusDays(3).withHour(11).withMinute(0)
                .truncatedTo(ChronoUnit.MINUTES).toString());
        EmailEnvio envio = emailEnvioService.registrarYPublicar(6501L, medica);

        mockMvc.perform(get("/respuesta/confirmar").param("token", envio.getTokenRespuesta()))
                .andExpect(content().string(containsString("/respuesta/cita.ics?token=" + envio.getTokenRespuesta())));
        mockMvc.perform(get("/respuesta/cita.ics").param("token", envio.getTokenRespuesta()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", containsString("text/calendar")))
                .andExpect(header().string("Content-Disposition", containsString("cita.ics")))
                .andExpect(content().string(containsString("UID:cita-6501@prescripcion-ejercicio")));

        // Un enlace sustituido por otra propuesta ya no da el archivo
        envio.setRevocado(true);
        emailEnvioRepository.save(envio);
        mockMvc.perform(get("/respuesta/cita.ics").param("token", envio.getTokenRespuesta()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/respuesta/cita.ics").param("token", "no-existe"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(not(containsString("BEGIN:VCALENDAR"))));
    }
}

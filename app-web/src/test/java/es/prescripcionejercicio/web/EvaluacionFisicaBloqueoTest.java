package es.prescripcionejercicio.web;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;

import es.prescripcionejercicio.DatosPrueba;
import es.prescripcionejercicio.PruebaWebBase;
import es.prescripcionejercicio.entity.EmailEnvio;
import es.prescripcionejercicio.entity.EstadoRespuesta;
import es.prescripcionejercicio.repository.EmailEnvioRepository;
import es.prescripcionejercicio.service.EmailEnvioService;

import static es.prescripcionejercicio.DatosPrueba.instancia;
import static es.prescripcionejercicio.DatosPrueba.resumen;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** La evaluación física es invisible e inaccesible hasta que el paciente confirma la cita. */
class EvaluacionFisicaBloqueoTest extends PruebaWebBase {

    @Autowired
    private EmailEnvioService emailEnvioService;

    @Autowired
    private EmailEnvioRepository emailEnvioRepository;

    private EmailEnvio notificar(long processInstanceId) {
        when(emailKafkaProducer.publicar(any())).thenReturn(CompletableFuture.completedFuture(null));
        return emailEnvioService.registrarYPublicar(processInstanceId, DatosPrueba.evaluacionMedica(true));
    }

    private void prepararTareaFisica(long tarea, long processInstanceId) {
        when(clienteKie.tareasPotenciales("fisio1", 0, 50))
                .thenReturn(List.of(resumen(tarea, "Evaluación física", "Ready", processInstanceId)));
        when(clienteKie.tarea(tarea))
                .thenReturn(instancia(tarea, "EvaluacionFisica", "Evaluación física", "Ready", processInstanceId));
        when(clienteKie.variables(processInstanceId))
                .thenReturn(Map.of("evaluacionMedica", DatosPrueba.evaluacionMedica(true)));
    }

    @Test
    void sinConfirmar_noApareceEnElListadoNiSePuedeAbrirNiCompletar() throws Exception {
        notificar(201L);
        prepararTareaFisica(21L, 201L);

        mockMvc.perform(get("/tasks").with(user("fisio1").roles("FISIO1")))
                .andExpect(status().isOk())
                .andExpect(content().string(allOf(
                        containsString("No hay evaluaciones físicas pendientes."),
                        not(containsString("/fisio1/tasks/21")))));

        mockMvc.perform(get("/fisio1/tasks/21").with(user("fisio1").roles("FISIO1")))
                .andExpect(redirectedUrl("/tasks"))
                .andExpect(flash().attribute("error", UiController.MENSAJE_CITA_SIN_CONFIRMAR));

        mockMvc.perform(post("/fisio1/tasks/21/evaluacion-fisica").with(csrf()).with(user("fisio1").roles("FISIO1"))
                        .param("dolorEscala", "3"))
                .andExpect(redirectedUrl("/tasks"))
                .andExpect(flash().attribute("error", UiController.MENSAJE_CITA_SIN_CONFIRMAR));

        verify(clienteKie, never()).reclamar(anyLong(), anyString());
        verify(clienteKie, never()).iniciar(anyLong(), anyString());
        verify(clienteKie, never()).completar(anyLong(), anyString(), any());
    }

    @Test
    void solicitudDeNuevaCita_mantieneElBloqueo() throws Exception {
        EmailEnvio envio = notificar(202L);
        emailEnvioService.registrarRespuesta(envio.getTokenRespuesta(), EstadoRespuesta.SOLICITA_NUEVA_CITA);
        prepararTareaFisica(22L, 202L);

        mockMvc.perform(get("/tasks").with(user("fisio1").roles("FISIO1")))
                .andExpect(content().string(not(containsString("/fisio1/tasks/22"))));
    }

    @Test
    void trasConfirmar_apareceYSePuedeAbrir() throws Exception {
        EmailEnvio envio = notificar(203L);
        prepararTareaFisica(23L, 203L);

        mockMvc.perform(get("/respuesta/confirmar").param("token", envio.getTokenRespuesta()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/tasks").with(user("fisio1").roles("FISIO1")))
                .andExpect(content().string(allOf(
                        containsString("href=\"/fisio1/tasks/23\""),
                        containsString("Lucía Martínez García"))));
        mockMvc.perform(get("/fisio1/tasks/23").with(user("fisio1").roles("FISIO1")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Completar evaluación física")));
        verify(clienteKie).reclamar(23L, "fisio1");
    }

    @Test
    void completeMedica_conRevision_notificaDespuesDeCompletar() throws Exception {
        when(emailKafkaProducer.publicar(any())).thenReturn(CompletableFuture.completedFuture(null));
        when(clienteKie.tarea(24L))
                .thenReturn(instancia(24, "EvaluacionMedica", "Evaluación médica", "InProgress", 204L));

        mockMvc.perform(post("/medico/tasks/24/evaluacion-medica").with(csrf()).with(user("medico").roles("MEDICO"))
                        .param("nombre", "Lucía").param("apellidos", "Martínez García")
                        .param("email", "paciente@example.com").param("necesitaRevisionFisio", "true"))
                .andExpect(redirectedUrl("/tasks"))
                .andExpect(flash().attribute("mensaje", containsString("notificación")));

        InOrder orden = inOrder(clienteKie, emailKafkaProducer);
        orden.verify(clienteKie).completar(anyLong(), anyString(), any());
        orden.verify(emailKafkaProducer).publicar(any());
        assertThat(emailEnvioService.ultimaNotificacion(204L)).isPresent();
    }

    @Test
    void completeMedica_sinRevision_noNotifica() throws Exception {
        when(clienteKie.tarea(25L))
                .thenReturn(instancia(25, "EvaluacionMedica", "Evaluación médica", "InProgress", 205L));

        mockMvc.perform(post("/medico/tasks/25/evaluacion-medica").with(csrf()).with(user("medico").roles("MEDICO"))
                        .param("nombre", "Lucía").param("apellidos", "Martínez García")
                        .param("email", "paciente@example.com").param("_necesitaRevisionFisio", "on"))
                .andExpect(redirectedUrl("/tasks"));

        verify(emailKafkaProducer, never()).publicar(any());
        assertThat(emailEnvioService.ultimaNotificacion(205L)).isEmpty();
    }

    @Test
    void completeMedica_falloDeKafka_noBloqueaElFlujo() throws Exception {
        when(emailKafkaProducer.publicar(any())).thenThrow(new org.springframework.kafka.KafkaException("Sin broker"));
        when(clienteKie.tarea(26L))
                .thenReturn(instancia(26, "EvaluacionMedica", "Evaluación médica", "InProgress", 206L));

        mockMvc.perform(post("/medico/tasks/26/evaluacion-medica").with(csrf()).with(user("medico").roles("MEDICO"))
                        .param("nombre", "Lucía").param("apellidos", "Martínez García")
                        .param("email", "paciente@example.com")
                        .param("necesitaRevisionFisio", "true"))
                .andExpect(redirectedUrl("/tasks"));

        verify(clienteKie).completar(anyLong(), anyString(), any());
        assertThat(emailEnvioService.ultimaNotificacion(206L))
                .hasValueSatisfying(e -> assertThat(e.getEstadoEnvio()).hasToString("ERROR"));
    }
}

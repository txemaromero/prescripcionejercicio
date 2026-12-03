package es.prescripcionejercicio.web;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import es.prescripcionejercicio.kie.KieException;
import es.prescripcionejercicio.kie.Tarea;
import es.prescripcionejercicio.PruebaWebBase;

import static es.prescripcionejercicio.DatosPrueba.evaluacionMedica;
import static es.prescripcionejercicio.DatosPrueba.instancia;
import static es.prescripcionejercicio.DatosPrueba.resumen;
import static es.prescripcionejercicio.DatosPrueba.variablesHastaEntrenamiento;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Inicio del proceso, listado filtrado por perfil y apertura de tareas (claim/start según estado). */
class UiControllerTareasTest extends PruebaWebBase {

    @Test
    void start_iniciaLaInstanciaYRedirigeATareas() throws Exception {
        when(clienteKie.iniciarProceso()).thenReturn(5L);

        mockMvc.perform(post("/start").with(csrf()).with(user("medico").roles("MEDICO")))
                .andExpect(redirectedUrl("/tasks"))
                .andExpect(flash().attribute("mensaje", containsString("instancia 5")));

        verify(clienteKie).iniciarProceso();
    }

    @Test
    void listTasks_medicoSoloVeSusTiposDeTarea() throws Exception {
        when(clienteKie.tareasPotenciales("medico", 0, 50)).thenReturn(List.of(
                resumen(1, "Evaluación médica", "Ready", 10),
                resumen(2, "Seguimiento médico", "Reserved", 11),
                resumen(3, "Evaluación física", "Ready", 12),
                resumen(4, "Diseño de entrenamiento", "Ready", 13)));
        when(clienteKie.variables(11L))
                .thenReturn(Map.of("evaluacionMedica", evaluacionMedica(true)));

        mockMvc.perform(get("/tasks").with(user("medico").roles("MEDICO")))
                .andExpect(status().isOk())
                .andExpect(view().name("tasks"))
                .andExpect(content().string(allOf(
                        containsString("Evaluaciones médicas pendientes"),
                        containsString("Seguimientos médicos pendientes"),
                        containsString("Nuevo paciente"),
                        containsString("Lucía Martínez García"),
                        containsString("href=\"/medico/tasks/1\""),
                        containsString("href=\"/medico/tasks/2\""),
                        containsString("Abrir evaluación médica"),
                        not(containsString("/medico/tasks/3")),
                        not(containsString("/medico/tasks/4")))));
        // La primera evaluación médica no necesita leer variables
        verify(clienteKie, never()).variables(10L);
    }

    @Test
    void listTasks_pacienteLeidoDeVariablesComoLinkedHashMap() throws Exception {
        Map<String, Object> evaluacionComoMapa = new LinkedHashMap<>();
        evaluacionComoMapa.put("nombre", "Carlos");
        evaluacionComoMapa.put("apellidos", "Ruiz Pérez");
        // Enum anidado envuelto con su tipo, como lo serializa KIE Server
        evaluacionComoMapa.put("nivelActividad", Map.of("es.prescripcionejercicio.NivelActividad", "LIGERO"));
        when(clienteKie.tareasPotenciales("fisio2", 0, 50)).thenReturn(List.of(
                resumen(7, "Subir entrenamiento", "Ready", 20)));
        when(clienteKie.variables(20L)).thenReturn(
                Map.of("evaluacionMedica", Map.of("es.prescripcionejercicio.EvaluacionMedica", evaluacionComoMapa)));

        mockMvc.perform(get("/tasks").with(user("fisio2").roles("FISIO2")))
                .andExpect(status().isOk())
                .andExpect(content().string(allOf(
                        containsString("Diseños de entrenamiento pendientes"),
                        containsString("No hay diseños de entrenamiento pendientes."),
                        containsString("Entrenamientos pendientes de publicación"),
                        containsString("Carlos Ruiz Pérez"),
                        containsString("href=\"/fisio2/tasks/7\""))));
    }

    @Test
    void listTasks_adminVeTodasLasCategorias() throws Exception {
        when(clienteKie.tareasPotenciales("admin", 0, 50)).thenReturn(List.of(
                resumen(1, "Evaluación médica", "Ready", 10),
                resumen(8, "Seguimiento fisioterapéutico", "Ready", 11)));
        when(clienteKie.variables(11L))
                .thenReturn(Map.of("evaluacionMedica", evaluacionMedica(true)));

        mockMvc.perform(get("/tasks").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(model().attribute("categorias", org.hamcrest.Matchers.hasSize(8)))
                .andExpect(content().string(allOf(
                        containsString("href=\"/admin/tasks/1\""),
                        containsString("href=\"/admin/tasks/8\""),
                        containsString("No hay prescripciones físicas pendientes."),
                        containsString("No hay citas pendientes de reprogramar."))));
    }

    @Test
    void showTask_ready_reclamaEIniciaYMuestraLaEvaluacion() throws Exception {
        when(clienteKie.tarea(1L))
                .thenReturn(instancia(1, "EvaluacionMedica", "Evaluación médica", "Ready", 10));
        when(clienteKie.variables(10L)).thenReturn(Map.of());

        mockMvc.perform(get("/medico/tasks/1").with(user("medico").roles("MEDICO")))
                .andExpect(status().isOk())
                .andExpect(view().name("evaluacion"))
                .andExpect(model().attribute("accion", "/medico/tasks/1/evaluacion-medica"))
                .andExpect(content().string(allOf(
                        containsString("Completar evaluación médica"),
                        containsString("Rellenar datos de prueba"),
                        containsString("Necesita revisión por fisioterapeuta"))));

        InOrder orden = inOrder(clienteKie);
        orden.verify(clienteKie).reclamar(1L, "medico");
        orden.verify(clienteKie).iniciar(1L, "medico");
    }

    @Test
    void showTask_reserved_soloInicia() throws Exception {
        when(clienteKie.tarea(2L))
                .thenReturn(instancia(2, "EvaluacionMedica", "Evaluación médica", "Reserved", 10));
        when(clienteKie.variables(10L)).thenReturn(Map.of());

        mockMvc.perform(get("/medico/tasks/2").with(user("medico").roles("MEDICO")))
                .andExpect(status().isOk());

        verify(clienteKie, never()).reclamar(anyLong(), anyString());
        verify(clienteKie).iniciar(2L, "medico");
    }

    @Test
    void showTask_inProgress_noReclamaNiInicia() throws Exception {
        when(clienteKie.tarea(3L))
                .thenReturn(instancia(3, "EvaluacionMedica", "Evaluación médica", "InProgress", 10));
        when(clienteKie.variables(10L)).thenReturn(Map.of());

        mockMvc.perform(get("/admin/tasks/3").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(model().attribute("accion", "/admin/tasks/3/evaluacion-medica"));

        verify(clienteKie, never()).reclamar(anyLong(), anyString());
        verify(clienteKie, never()).iniciar(anyLong(), anyString());
    }

    @Test
    void errorKie_tareaInexistente_404() throws Exception {
        when(clienteKie.tarea(999L)).thenThrow(new KieException("Task with id 999 not found", 404));

        mockMvc.perform(get("/medico/tasks/999").with(user("medico").roles("MEDICO")))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("Tarea no encontrada")));
    }

    @Test
    void errorKie_operacionRechazada_409() throws Exception {
        when(clienteKie.tarea(5L))
                .thenReturn(instancia(5, "EvaluacionMedica", "Evaluación médica", "Reserved", 10));
        org.mockito.Mockito.doThrow(new KieException("User 'medico' does not have permissions", 403)).when(clienteKie)
                .iniciar(5L, "medico");

        mockMvc.perform(get("/medico/tasks/5").with(user("medico").roles("MEDICO")))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Operación no permitida")));
    }

    @Test
    void errorKie_servidorNoDisponible_503() throws Exception {
        when(clienteKie.tareasPotenciales("medico", 0, 50))
                .thenThrow(new KieException("Connection refused"));

        mockMvc.perform(get("/tasks").with(user("medico").roles("MEDICO")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().string(containsString("Comprueba que KIE Server está en marcha")));
    }

    @Test
    void showTask_actorSaleDeLaSesion() throws Exception {
        when(clienteKie.tarea(4L))
                .thenReturn(instancia(4, "EvaluacionMedica", "Evaluación médica", "Ready", 10));
        when(clienteKie.variables(10L)).thenReturn(variablesHastaEntrenamiento());

        // Un parámetro "user" en la URL no cambia la identidad usada con KIE Server
        mockMvc.perform(get("/admin/tasks/4").param("user", "medico").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk());

        verify(clienteKie).reclamar(4L, "admin");
        verify(clienteKie).iniciar(4L, "admin");
    }
}

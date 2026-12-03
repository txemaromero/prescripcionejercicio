package es.prescripcionejercicio.web;

import static es.prescripcionejercicio.DatosPrueba.instancia;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestPropertySource;

import es.prescripcionejercicio.PruebaWebBase;

/** Mejora 17: métricas para Prometheus (solo con el token de METRICAS_TOKEN) y métricas del proceso. */
@AutoConfigureMetrics
@TestPropertySource(properties = "app.metricas.token=token-de-prueba")
class MetricasTest extends PruebaWebBase {

    private String metricas() throws Exception {
        return mockMvc.perform(get("/actuator/prometheus").header(HttpHeaders.AUTHORIZATION, "Bearer token-de-prueba"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void sinTokenNiConUnaSesionDeAdministradorHayMetricas() throws Exception {
        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));
        mockMvc.perform(get("/actuator/prometheus").header(HttpHeaders.AUTHORIZATION, "Bearer otro"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/prometheus").with(user("admin").roles("ADMIN")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void lasTareasCompletadasYLosEventosDelProcesoSeCuentan() throws Exception {
        when(clienteKie.tarea(71L)).thenReturn(instancia(71, "SeguimientoMedico", "Seguimiento médico", "InProgress", 7101L));

        mockMvc.perform(post("/medico/tasks/71/seguimiento-medico").with(csrf()).with(user("medico").roles("MEDICO"))
                        .param("necesitaContinuar", "true").param("cambiaPrescripcion", "false"))
                .andExpect(status().is3xxRedirection());

        assertThat(metricas())
                .contains("prescripcion_tareas_completadas_total{application=\"app-web\",tarea=\"SeguimientoMedico\"}")
                .contains("prescripcion_eventos_total{accion=\"TAREA_COMPLETADA\",application=\"app-web\"}")
                .contains("prescripcion_notificaciones_pendientes{application=\"app-web\",estado=\"ERROR\"}")
                .contains("http_server_requests_seconds_count{application=\"app-web\"");
    }
}

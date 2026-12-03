package es.prescripcionejercicio.web;

import org.junit.jupiter.api.Test;

import es.prescripcionejercicio.PruebaWebBase;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Mejora 13.8: endpoints de salud e información para Docker y la monitorización. */
class MonitorizacionTest extends PruebaWebBase {

    @Test
    void livenessYReadiness_sonPublicosYNoDependenDeServiciosExternos() throws Exception {
        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void saludGeneral_sinSesionMuestraSoloElEstado() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(jsonPath("$.status").exists())
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    @Test
    void saludGeneral_elAdministradorVeCadaComponente() throws Exception {
        // El estado de KIE depende de si hay un KIE Server en marcha: solo se comprueba que se informa
        mockMvc.perform(get("/actuator/health").with(user("admin").roles("ADMIN")))
                .andExpect(jsonPath("$.components.db.status").value("UP"))
                .andExpect(jsonPath("$.components.kieServer.status").exists())
                .andExpect(jsonPath("$.components.kieServer.details.contenedor").value(CONTAINER))
                .andExpect(jsonPath("$.components.mail").doesNotExist());
        mockMvc.perform(get("/actuator/health").with(user("fisio1").roles("FISIO1")))
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    @Test
    void info_esPublicaYElRestoDeEndpointsNoSeExponen() throws Exception {
        mockMvc.perform(get("/actuator/info"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aplicacion.nombre").value("app-web"));
        mockMvc.perform(get("/actuator/env"))
                .andExpect(redirectedUrl("/login"));
        mockMvc.perform(get("/actuator/env").with(user("admin").roles("ADMIN")))
                .andExpect(status().isNotFound());
    }
}

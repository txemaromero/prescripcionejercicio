package es.prescripcionejercicio.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import es.prescripcionejercicio.PruebaWebBase;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.logout;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Autenticación, aterrizaje por rol y separación de áreas, tareas y formularios entre perfiles. */
class SeguridadTest extends PruebaWebBase {

    @Test
    void anonimo_enTasks_redirigeALogin() throws Exception {
        mockMvc.perform(get("/tasks"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/medico", "/fisio1/tasks/1", "/admin", "/"})
    void anonimo_enAreasYTareas_redirigeALogin(String ruta) throws Exception {
        mockMvc.perform(get(ruta)).andExpect(redirectedUrl("/login"));
    }

    @Test
    void paginaDeLoginYRecursosEstaticos_sonPublicos() throws Exception {
        mockMvc.perform(get("/login")).andExpect(status().isOk());
        mockMvc.perform(get("/css/styles.css")).andExpect(status().isOk());
        mockMvc.perform(get("/js/datos-prueba.js")).andExpect(status().isOk());
    }

    @ParameterizedTest
    @CsvSource({"medico,medico", "fisio1,fisio1", "fisio2,fisio2", "admin,admin"})
    void loginDeLosCuatroUsuarios(String usuario, String clave) throws Exception {
        mockMvc.perform(formLogin("/login").user(usuario).password(clave))
                .andExpect(authenticated().withUsername(usuario))
                .andExpect(redirectedUrl("/"));
    }

    @Test
    void loginIncorrecto_vuelveAlFormularioConError() throws Exception {
        mockMvc.perform(formLogin("/login").user("medico").password("incorrecta"))
                .andExpect(unauthenticated())
                .andExpect(redirectedUrl("/login?error"));
    }

    @ParameterizedTest
    @CsvSource({"medico,MEDICO,/medico", "fisio1,FISIO1,/fisio1", "fisio2,FISIO2,/fisio2", "admin,ADMIN,/admin"})
    void cadaRolAterrizaEnSuArea(String usuario, String rol, String area) throws Exception {
        mockMvc.perform(get("/").with(user(usuario).roles(rol)))
                .andExpect(redirectedUrl(area));
        mockMvc.perform(get(area).with(user(usuario).roles(rol)))
                .andExpect(status().isOk());
    }

    @Test
    void medico_enAreaDeFisio1_recibe403() throws Exception {
        mockMvc.perform(get("/fisio1").with(user("medico").roles("MEDICO")))
                .andExpect(status().isForbidden());
    }

    @Test
    void medico_enTareaDeFisio1_recibe403SinTocarKie() throws Exception {
        mockMvc.perform(get("/fisio1/tasks/1").with(user("medico").roles("MEDICO")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(clienteKie);
    }

    @ParameterizedTest
    @CsvSource({"fisio1,FISIO1,/fisio1/tasks/1/evaluacion-medica",
                "fisio1,FISIO1,/medico/tasks/1/evaluacion-medica",
                "fisio2,FISIO2,/fisio2/tasks/1/seguimiento-fisio",
                "medico,MEDICO,/medico/tasks/1/evaluacion-fisica",
                "medico,MEDICO,/fisio1/tasks/1/evaluacion-medica",
                "medico,MEDICO,/admin/tasks/1/evaluacion-medica",
                "fisio1,FISIO1,/fisio1/tasks/1/subir-entrenamiento",
                "fisio2,FISIO2,/fisio2/tasks/1/prescripcion",
                "fisio2,FISIO2,/fisio2/tasks/1/reprogramar-cita",
                "medico,MEDICO,/medico/tasks/1/reprogramar-cita"})
    void postDeFormularioDeOtroPerfil_recibe403(String usuario, String rol, String ruta) throws Exception {
        mockMvc.perform(post(ruta).with(csrf()).with(user(usuario).roles(rol)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(clienteKie);
    }

    @Test
    void soloMedicoYAdminInicianElProceso() throws Exception {
        mockMvc.perform(post("/start").with(csrf()).with(user("fisio1").roles("FISIO1")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/start").with(csrf()).with(user("fisio2").roles("FISIO2")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(clienteKie);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/medico", "/fisio1", "/fisio2", "/admin"})
    void admin_accedeATodasLasAreas(String area) throws Exception {
        mockMvc.perform(get(area).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/admin", "/medico", "/fisio2"})
    void fisio1_noAccedeAAreasAjenas(String area) throws Exception {
        mockMvc.perform(get(area).with(user("fisio1").roles("FISIO1")))
                .andExpect(status().isForbidden());
    }

    @Test
    void logout_invalidaLaSesionYVuelveAlLogin() throws Exception {
        mockMvc.perform(logout("/logout"))
                .andExpect(unauthenticated())
                .andExpect(redirectedUrl("/login?logout"));
    }
}

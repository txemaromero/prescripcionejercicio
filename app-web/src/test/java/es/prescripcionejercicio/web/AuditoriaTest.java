package es.prescripcionejercicio.web;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import es.prescripcionejercicio.PruebaWebBase;
import es.prescripcionejercicio.entity.EventoAuditoria;
import es.prescripcionejercicio.repository.EventoAuditoriaRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Mejora 13.2: auditoría de accesos y operaciones. */
class AuditoriaTest extends PruebaWebBase {

    @Autowired
    private EventoAuditoriaRepository repository;

    private boolean hay(String accion, String usuario, String detalle) {
        return repository.findByAccionOrderByIdDesc(accion).stream()
                .anyMatch(e -> e.getUsuario().equals(usuario) && (detalle == null || String.valueOf(e.getDetalle()).contains(detalle)));
    }

    @Test
    void inicioDeSesionCorrectoYFallido() throws Exception {
        mockMvc.perform(formLogin("/login").user("fisio2").password("fisio2"));
        mockMvc.perform(formLogin("/login").user("fisio2").password("incorrecta"));

        assertThat(hay("LOGIN", "fisio2", null)).isTrue();
        assertThat(hay("LOGIN_FALLIDO", "fisio2", "BadCredentials")).isTrue();
    }

    @Test
    void accesoDenegadoAUnAreaAjena() throws Exception {
        mockMvc.perform(get("/fisio2").with(user("medico").roles("MEDICO"))).andExpect(status().isForbidden());

        assertThat(hay("ACCESO_DENEGADO", "medico", "GET /fisio2")).isTrue();
    }

    @Test
    void inicioDelProceso() throws Exception {
        when(clienteKie.iniciarProceso()).thenReturn(321L);

        mockMvc.perform(post("/start").with(csrf()).with(user("medico").roles("MEDICO")));

        assertThat(hay("PROCESO_INICIADO", "medico", "Instancia 321")).isTrue();
        // Registro de accesos por paciente: el evento queda enlazado a su proceso
        assertThat(repository.findByAccionOrderByIdDesc("PROCESO_INICIADO")).first()
                .extracting(EventoAuditoria::getProcessInstanceId).isEqualTo(321L);
    }

    @Test
    void paginaDeAuditoria_soloParaAdmin() throws Exception {
        repository.save(new EventoAuditoria("medico", "PRUEBA_AUDITORIA", "Evento de prueba", "127.0.0.1"));

        mockMvc.perform(get("/admin/auditoria").param("usuario", "medico").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(allOf(containsString("PRUEBA_AUDITORIA"), containsString("Evento de prueba"))));
        mockMvc.perform(get("/admin/auditoria").with(user("fisio1").roles("FISIO1")))
                .andExpect(status().isForbidden());
    }
}

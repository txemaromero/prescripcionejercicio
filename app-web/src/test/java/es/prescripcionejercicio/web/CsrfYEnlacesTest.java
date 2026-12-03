package es.prescripcionejercicio.web;

import java.time.LocalDateTime;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import es.prescripcionejercicio.DatosPrueba;
import es.prescripcionejercicio.PruebaWebBase;
import es.prescripcionejercicio.entity.EmailEnvio;
import es.prescripcionejercicio.entity.EstadoRespuesta;
import es.prescripcionejercicio.repository.EmailEnvioRepository;
import es.prescripcionejercicio.service.EmailEnvioService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Mejora 13.2: CSRF activo y enlaces de cita con caducidad, revocación y uso único. */
class CsrfYEnlacesTest extends PruebaWebBase {

    @Autowired
    private EmailEnvioService emailEnvioService;

    @Autowired
    private EmailEnvioRepository emailEnvioRepository;

    private EmailEnvio notificar(long processInstanceId) {
        when(emailKafkaProducer.publicar(any())).thenReturn(CompletableFuture.completedFuture(null));
        return emailEnvioService.registrarYPublicar(processInstanceId, DatosPrueba.evaluacionMedica(true));
    }

    @Test
    void postSinTokenCsrf_seRechaza() throws Exception {
        mockMvc.perform(post("/start").with(user("medico").roles("MEDICO")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(clienteKie);
    }

    @Test
    void losFormulariosRenderizadosIncluyenElTokenCsrf() throws Exception {
        mockMvc.perform(get("/login"))
                .andExpect(content().string(containsString("name=\"_csrf\"")));
        mockMvc.perform(get("/medico").with(user("medico").roles("MEDICO")))
                .andExpect(content().string(containsString("name=\"_csrf\"")));
    }

    @Test
    void enlaceDeCita_caducaSegunLaConfiguracion() throws Exception {
        EmailEnvio envio = notificar(401L);
        assertThat(envio.getFechaExpiracion()).isEqualTo(envio.getFechaCreacion().plusDays(7));
        envio.setFechaExpiracion(LocalDateTime.now().minusMinutes(1));
        emailEnvioRepository.save(envio);

        mockMvc.perform(get("/respuesta/confirmar").param("token", envio.getTokenRespuesta()))
                .andExpect(status().isGone())
                .andExpect(content().string(containsString("Enlace caducado")));
        assertThat(emailEnvioService.pacienteHaConfirmado(401L)).isFalse();
    }

    @Test
    void enlaceRevocado_noSirve() throws Exception {
        EmailEnvio envio = notificar(402L);
        envio.setRevocado(true);
        emailEnvioRepository.save(envio);

        mockMvc.perform(get("/respuesta/confirmar").param("token", envio.getTokenRespuesta()))
                .andExpect(status().isGone())
                .andExpect(content().string(containsString("Enlace sustituido")));
    }

    @Test
    void enlaceDeUnSoloUso_repetirEsInocuoYCambiarDeRespuestaNo() throws Exception {
        EmailEnvio envio = notificar(403L);

        mockMvc.perform(get("/respuesta/confirmar").param("token", envio.getTokenRespuesta()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/respuesta/confirmar").param("token", envio.getTokenRespuesta()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Cita confirmada")));
        mockMvc.perform(get("/respuesta/nueva-cita").param("token", envio.getTokenRespuesta()))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Ya has respondido")));

        assertThat(emailEnvioRepository.findById(envio.getId()).orElseThrow().getEstadoRespuesta())
                .isEqualTo(EstadoRespuesta.CONFIRMADO);
    }
}

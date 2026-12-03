package es.prescripcionejercicio.web;

import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import es.prescripcionejercicio.PruebaWebBase;

/** HSTS detrás del proxy HTTPS: solo en un dominio real por HTTPS, nunca en localhost ni por HTTP. */
class CabecerasSeguridadTest extends PruebaWebBase {

    private static final String HSTS = "Strict-Transport-Security";

    private static RequestPostProcessor servidor(String nombre) {
        return peticion -> {
            peticion.setServerName(nombre);
            return peticion;
        };
    }

    @Test
    void hstsEnUnDominioRealServidoPorHttps() throws Exception {
        mockMvc.perform(get("/login").secure(true).with(servidor("prescripcion.example.org")))
                .andExpect(header().string(HSTS, startsWith("max-age=31536000")));
    }

    @Test
    void sinHstsEnLocalhostAunqueSeaHttps() throws Exception {
        mockMvc.perform(get("/login").secure(true).with(servidor("localhost")))
                .andExpect(header().doesNotExist(HSTS));
    }

    @Test
    void sinHstsPorHttp() throws Exception {
        mockMvc.perform(get("/login").with(servidor("prescripcion.example.org")))
                .andExpect(header().doesNotExist(HSTS));
    }
}

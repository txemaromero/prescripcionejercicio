package es.prescripcionejercicio.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import es.prescripcionejercicio.PruebaWebBase;
import es.prescripcionejercicio.repository.EventoAuditoriaRepository;

/**
 * Límites de intentos: bloqueo del login por fallos de un usuario o de una IP y límite de peticiones por IP en
 * las rutas públicas con token. El reloj está controlado: cada prueba lo adelanta una hora, así que empieza sin
 * bloqueos ni ventanas abiertas de las anteriores.
 */
@TestPropertySource(properties = {
        "app.seguridad.login.max-fallos=3",
        "app.seguridad.login.max-fallos-ip=5",
        "app.seguridad.login.bloqueo-minutos=15",
        "app.seguridad.publico.max-peticiones-minuto=4"})
class LimitesIntentosTest extends PruebaWebBase {

    private static final AtomicReference<Instant> AHORA = new AtomicReference<>(Instant.parse("2026-12-01T10:00:00Z"));
    private static final String RUTA_PUBLICA = "/respuesta/confirmar?token=00000000-0000-0000-0000-000000000000";

    @MockitoBean
    private Clock reloj;

    @Autowired
    private EventoAuditoriaRepository auditoria;

    @BeforeEach
    void relojControlado() {
        AHORA.updateAndGet(instante -> instante.plus(Duration.ofHours(1)));
        when(reloj.instant()).thenAnswer(invocacion -> AHORA.get());
    }

    private static void avanzar(Duration duracion) {
        AHORA.updateAndGet(instante -> instante.plus(duracion));
    }

    private static RequestPostProcessor desde(String ip) {
        return peticion -> {
            peticion.setRemoteAddr(ip);
            return peticion;
        };
    }

    private ResultActions login(String usuario, String clave, String ip) throws Exception {
        return mockMvc.perform(post("/login").param("username", usuario).param("password", clave)
                .with(csrf()).with(desde(ip)));
    }

    private long eventos(String accion) {
        return auditoria.findByAccionOrderByIdDesc(accion).size();
    }

    @Test
    void tresFallosBloqueanAlUsuarioAunqueDespuesAcierteLaContrasena() throws Exception {
        long bloqueosAntes = eventos("LOGIN_BLOQUEADO");
        for (int i = 0; i < 3; i++) {
            login("medico", "incorrecta", "10.0.0.1").andExpect(redirectedUrl("/login?error"));
        }
        // El bloqueo es del usuario: también desde otra IP y con la contraseña correcta
        login("medico", "medico", "10.0.0.2").andExpect(redirectedUrl("/login?bloqueado"));
        assertThat(eventos("LOGIN_BLOQUEADO")).isEqualTo(bloqueosAntes + 1);
        // Los demás usuarios no se ven afectados
        login("fisio1", "fisio1", "10.0.0.2").andExpect(redirectedUrl("/"));
        mockMvc.perform(get("/login").param("bloqueado", ""))
                .andExpect(content().string(Matchers.containsString("Demasiados intentos fallidos")));
    }

    @Test
    void elBloqueoTerminaPasadoElTiempo() throws Exception {
        for (int i = 0; i < 3; i++) {
            login("fisio1", "incorrecta", "10.0.0.3").andExpect(redirectedUrl("/login?error"));
        }
        avanzar(Duration.ofMinutes(14));
        login("fisio1", "fisio1", "10.0.0.3").andExpect(redirectedUrl("/login?bloqueado"));
        avanzar(Duration.ofMinutes(2));
        login("fisio1", "fisio1", "10.0.0.3").andExpect(redirectedUrl("/"));
    }

    @Test
    void unLoginCorrectoReiniciaLosFallosDelUsuario() throws Exception {
        login("fisio2", "incorrecta", "10.0.0.4").andExpect(redirectedUrl("/login?error"));
        login("fisio2", "incorrecta", "10.0.0.4").andExpect(redirectedUrl("/login?error"));
        login("fisio2", "fisio2", "10.0.0.4").andExpect(redirectedUrl("/"));
        login("fisio2", "incorrecta", "10.0.0.4").andExpect(redirectedUrl("/login?error"));
        login("fisio2", "incorrecta", "10.0.0.4").andExpect(redirectedUrl("/login?error"));
        login("fisio2", "fisio2", "10.0.0.4").andExpect(redirectedUrl("/"));
    }

    @Test
    void demasiadosFallosDesdeUnaIpBloqueanEsaIpParaCualquierUsuario() throws Exception {
        for (int i = 1; i <= 5; i++) {
            login("intruso" + i, "incorrecta", "10.0.0.5").andExpect(redirectedUrl("/login?error"));
        }
        login("admin", "admin", "10.0.0.5").andExpect(redirectedUrl("/login?bloqueado"));
        login("admin", "admin", "10.0.0.6").andExpect(redirectedUrl("/"));
    }

    @Test
    void lasRutasPublicasConTokenTienenUnLimitePorIpYMinuto() throws Exception {
        long excesosAntes = eventos("LIMITE_PETICIONES");
        for (int i = 0; i < 4; i++) {
            mockMvc.perform(get(RUTA_PUBLICA).with(desde("10.0.1.1")))
                    .andExpect(status().is(Matchers.not(429)));
        }
        mockMvc.perform(get(RUTA_PUBLICA).with(desde("10.0.1.1")))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "60"))
                .andExpect(content().string(Matchers.containsString("Vuelve a intentarlo dentro de 60 segundos")));
        mockMvc.perform(get("/entrenamiento/resumen/no-existe").with(desde("10.0.1.1")))
                .andExpect(status().isTooManyRequests());
        // Solo el primer exceso de cada minuto queda en la auditoría, y sin el token
        assertThat(eventos("LIMITE_PETICIONES")).isEqualTo(excesosAntes + 1);
        assertThat(auditoria.findByAccionOrderByIdDesc("LIMITE_PETICIONES").get(0).getDetalle())
                .doesNotContain("00000000");
        // Otra IP no está limitada, y la primera vuelve a poder pasado el minuto
        mockMvc.perform(get(RUTA_PUBLICA).with(desde("10.0.1.2"))).andExpect(status().is(Matchers.not(429)));
        avanzar(Duration.ofSeconds(61));
        mockMvc.perform(get(RUTA_PUBLICA).with(desde("10.0.1.1"))).andExpect(status().is(Matchers.not(429)));
    }

    @Test
    void lasRutasNoPublicasNoCuentan() throws Exception {
        for (int i = 0; i < 10; i++) {
            mockMvc.perform(get("/login").with(desde("10.0.1.3"))).andExpect(status().isOk());
        }
        mockMvc.perform(get(RUTA_PUBLICA).with(desde("10.0.1.3"))).andExpect(status().is(Matchers.not(429)));
    }
}

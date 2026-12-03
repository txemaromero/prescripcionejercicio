package es.prescripcionejercicio.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;

import es.prescripcionejercicio.kie.ClienteKie;
import es.prescripcionejercicio.kie.KieException;

/** Mejora 13.8: salud de KIE Server según el estado del contenedor del kjar. */
class KieServerHealthIndicatorTest {

    private static final String CONTAINER = "exercise-prescription_1.0.0-SNAPSHOT";

    private final ClienteKie cliente = mock(ClienteKie.class);
    private final KieServerHealthIndicator indicador = new KieServerHealthIndicator(cliente);

    @BeforeEach
    void contenedor() {
        when(cliente.getContenedor()).thenReturn(CONTAINER);
    }

    @Test
    void contenedorArrancado_up() {
        when(cliente.estadoContenedor()).thenReturn(new ClienteKie.EstadoContenedor(true, "STARTED", "Info"));

        Health salud = indicador.health();

        assertThat(salud.getStatus()).isEqualTo(Status.UP);
        assertThat(salud.getDetails()).containsEntry("contenedor", CONTAINER);
    }

    @Test
    void contenedorDetenidoONoDesplegado_down() {
        when(cliente.estadoContenedor()).thenReturn(new ClienteKie.EstadoContenedor(true, "FAILED", "Info"));
        assertThat(indicador.health().getDetails()).containsEntry("estado", "FAILED");

        when(cliente.estadoContenedor()).thenReturn(new ClienteKie.EstadoContenedor(false, null, "No existe"));
        Health salud = indicador.health();
        assertThat(salud.getStatus()).isEqualTo(Status.DOWN);
        assertThat(salud.getDetails()).containsEntry("estado", "NO_DESPLEGADO");
    }

    @Test
    void kieServerInaccesible_down() {
        when(cliente.estadoContenedor()).thenThrow(new KieException("No se pudo contactar con KIE Server: Connection refused"));

        Health salud = indicador.health();

        assertThat(salud.getStatus()).isEqualTo(Status.DOWN);
        assertThat(salud.getDetails().get("error")).asString().contains("Connection refused");
    }
}

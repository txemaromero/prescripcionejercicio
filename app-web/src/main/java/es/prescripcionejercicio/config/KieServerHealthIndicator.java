package es.prescripcionejercicio.config;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

import es.prescripcionejercicio.kie.ClienteKie;

/**
 * Mejora 13.8: componente "kieServer" de /actuator/health. UP solo si el contenedor del kjar está
 * desplegado y arrancado. No forma parte de liveness (una caída de KIE no debe reiniciar app-web).
 */
@Component("kieServer")
public class KieServerHealthIndicator implements HealthIndicator {

    private final ClienteKie kie;

    public KieServerHealthIndicator(ClienteKie kie) {
        this.kie = kie;
    }

    @Override
    public Health health() {
        try {
            ClienteKie.EstadoContenedor contenedor = kie.estadoContenedor();
            if (contenedor.arrancado()) {
                return Health.up().withDetail("contenedor", kie.getContenedor()).build();
            }
            return Health.down()
                    .withDetail("contenedor", kie.getContenedor())
                    .withDetail("estado", contenedor.estado() != null ? contenedor.estado() : "NO_DESPLEGADO")
                    .withDetail("mensaje", String.valueOf(contenedor.mensaje()))
                    .build();
        } catch (RuntimeException e) {
            return Health.down().withDetail("contenedor", kie.getContenedor())
                    .withDetail("error", e.getClass().getSimpleName() + ": " + e.getMessage()).build();
        }
    }
}

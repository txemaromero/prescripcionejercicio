package es.prescripcionejercicio.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Conexión con KIE Server (propiedades kie.server.*). */
@ConfigurationProperties(prefix = "kie.server")
public record KieProperties(
        String url,
        String user,
        String password,
        String containerId,
        String processId,
        @DefaultValue("30000") long timeout) {
}

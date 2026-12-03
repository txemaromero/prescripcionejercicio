package es.prescripcionejercicio.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Conexión con Keycloak en modo oidc (propiedades app.keycloak.*). El navegador usa la URL pública (a través del
 * proxy), que es también el emisor de todos los tokens; app-web llama a Keycloak por la URL interna.
 */
@ConfigurationProperties(prefix = "app.keycloak")
public record KeycloakProperties(
        String urlPublica,
        String urlInterna,
        @DefaultValue("prescripcion") String realm,
        @DefaultValue("app-web") String clientId,
        String clientSecret) {

    public String realmPublico() {
        return urlPublica + "/realms/" + realm;
    }

    public String realmInterno() {
        return urlInterna + "/realms/" + realm;
    }

    /** Consola de administración de los usuarios del realm. */
    public String consolaUsuarios() {
        return urlPublica + "/admin/master/console/#/" + realm + "/users";
    }
}

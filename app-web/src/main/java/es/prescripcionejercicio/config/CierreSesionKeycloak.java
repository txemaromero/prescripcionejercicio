package es.prescripcionejercicio.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Al cerrar la sesión en app-web cierra también la de Keycloak (por el canal interno, con el refresh token): así el
 * siguiente inicio de sesión vuelve a pedir la contraseña. Un fallo de Keycloak no impide cerrar la sesión local.
 */
public class CierreSesionKeycloak implements LogoutHandler {

    private static final Logger log = LoggerFactory.getLogger(CierreSesionKeycloak.class);

    private final OAuth2AuthorizedClientRepository autorizados;
    private final KeycloakProperties keycloak;
    private final RestClient rest;

    public CierreSesionKeycloak(OAuth2AuthorizedClientRepository autorizados, KeycloakProperties keycloak,
                                RestClient rest) {
        this.autorizados = autorizados;
        this.keycloak = keycloak;
        this.rest = rest;
    }

    @Override
    public void logout(HttpServletRequest peticion, HttpServletResponse respuesta, Authentication autenticacion) {
        if (!(autenticacion instanceof OAuth2AuthenticationToken)) {
            return;
        }
        OAuth2AuthorizedClient cliente = autorizados.loadAuthorizedClient(OidcConfig.REGISTRO, autenticacion, peticion);
        if (cliente != null && cliente.getRefreshToken() != null) {
            MultiValueMap<String, String> formulario = new LinkedMultiValueMap<>();
            formulario.add("client_id", keycloak.clientId());
            formulario.add("client_secret", keycloak.clientSecret());
            formulario.add("refresh_token", cliente.getRefreshToken().getTokenValue());
            try {
                rest.post().uri(keycloak.realmInterno() + "/protocol/openid-connect/logout")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .body(formulario)
                        .retrieve()
                        .toBodilessEntity();
            } catch (RestClientException e) {
                log.warn("No se pudo cerrar la sesión de Keycloak de {}: {}", autenticacion.getName(), e.getMessage());
            }
        }
        autorizados.removeAuthorizedClient(OidcConfig.REGISTRO, autenticacion, peticion, respuesta);
    }
}

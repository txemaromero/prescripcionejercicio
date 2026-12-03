package es.prescripcionejercicio.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Piezas del modo oidc sin contexto de Spring: registros de cliente, roles del token y cierre de sesión. */
class OidcConfigTest {

    private final KeycloakProperties keycloak = new KeycloakProperties(
            "https://idp.example.org/auth", "http://keycloak:8080/auth", "prescripcion", "app-web", "secreto");
    private final OidcConfig config = new OidcConfig();

    private static OidcIdToken idToken(Map<String, Object> claims) {
        return new OidcIdToken("token", Instant.now(), Instant.now().plusSeconds(60),
                Map.of("sub", "1", "preferred_username", "medico", "roles", claims.get("roles")));
    }

    @Test
    void elNavegadorUsaLaUrlPublicaYElServidorLaInterna() {
        ClientRegistrationRepository registros = config.clientRegistrationRepository(keycloak);
        var usuarios = registros.findByRegistrationId(OidcConfig.REGISTRO).getProviderDetails();
        assertThat(usuarios.getAuthorizationUri())
                .isEqualTo("https://idp.example.org/auth/realms/prescripcion/protocol/openid-connect/auth");
        assertThat(usuarios.getTokenUri())
                .isEqualTo("http://keycloak:8080/auth/realms/prescripcion/protocol/openid-connect/token");
        assertThat(usuarios.getJwkSetUri()).startsWith("http://keycloak:8080/");
        // Emisor: siempre la URL pública (Keycloak con --hostname fijo), aunque app-web le hable por la interna
        assertThat(usuarios.getIssuerUri()).isEqualTo("https://idp.example.org/auth/realms/prescripcion");
        assertThat(usuarios.getUserInfoEndpoint().getUserNameAttributeName()).isEqualTo("preferred_username");
        assertThat(registros.findByRegistrationId(OidcConfig.REGISTRO_SERVICIO).getAuthorizationGrantType().getValue())
                .isEqualTo("client_credentials");
    }

    @Test
    void soloLosRolesDeLaAplicacionSeConviertenEnAutoridades() {
        OidcUserAuthority autoridad = new OidcUserAuthority(
                idToken(Map.of("roles", List.of("MEDICO", "kie-server", "offline_access"))));
        var roles = config.rolesDeKeycloak().mapAuthorities(Set.of(autoridad));
        assertThat(roles).extracting(GrantedAuthority::getAuthority).containsExactly("ROLE_MEDICO");
    }

    @Test
    void cerrarSesionCierraTambienLaSesionDeKeycloakConElRefreshToken() {
        RestClient.Builder constructor = RestClient.builder();
        MockRestServiceServer keycloakSimulado = MockRestServiceServer.bindTo(constructor).build();
        keycloakSimulado.expect(requestTo(
                        "http://keycloak:8080/auth/realms/prescripcion/protocol/openid-connect/logout"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().formDataContains(Map.of("client_id", "app-web", "refresh_token", "refresco")))
                .andRespond(withNoContent());
        OAuth2AuthorizedClientRepository autorizados = mock(OAuth2AuthorizedClientRepository.class);
        var registro = config.clientRegistrationRepository(keycloak).findByRegistrationId(OidcConfig.REGISTRO);
        OAuth2AuthorizedClient cliente = new OAuth2AuthorizedClient(registro, "medico",
                new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "acceso", Instant.now(),
                        Instant.now().plusSeconds(60)),
                new OAuth2RefreshToken("refresco", Instant.now()));
        OAuth2AuthenticationToken autenticacion = new OAuth2AuthenticationToken(
                new DefaultOidcUser(List.of(new SimpleGrantedAuthority("ROLE_MEDICO")),
                        idToken(Map.of("roles", List.of("MEDICO"))), "preferred_username"),
                List.of(new SimpleGrantedAuthority("ROLE_MEDICO")), OidcConfig.REGISTRO);
        when(autorizados.loadAuthorizedClient(eq(OidcConfig.REGISTRO), eq(autenticacion), any()))
                .thenReturn(cliente);

        new CierreSesionKeycloak(autorizados, keycloak, constructor.build())
                .logout(new MockHttpServletRequest(), new MockHttpServletResponse(), autenticacion);

        keycloakSimulado.verify();
        verify(autorizados).removeAuthorizedClient(eq(OidcConfig.REGISTRO), eq(autenticacion), any(), any());
    }
}

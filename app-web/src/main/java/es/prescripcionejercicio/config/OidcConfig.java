package es.prescripcionejercicio.config;

import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.authority.mapping.GrantedAuthoritiesMapper;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.AuthenticatedPrincipalOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Modo oidc (SEGURIDAD_MODO=oidc): login con Keycloak, roles desde el claim "roles" del token y llamadas a KIE
 * Server con el token de cada usuario o el de la cuenta de servicio. Los endpoints se configuran explícitamente
 * (sin descubrimiento al arrancar): el de autorización con la URL pública y el resto con la interna. El emisor de
 * los tokens es siempre la URL pública (Keycloak arranca con --hostname fijo).
 */
@Configuration
@ConditionalOnProperty(name = "app.seguridad.modo", havingValue = "oidc")
public class OidcConfig {

    public static final String REGISTRO = "keycloak";
    public static final String REGISTRO_SERVICIO = "keycloak-servicio";
    /** Roles de la aplicación; el resto de roles del realm (kie-server...) no se traducen a autoridades. */
    static final Set<String> ROLES_APLICACION = Set.of("MEDICO", "FISIO1", "FISIO2", "ADMIN");
    private static final String OIDC = "/protocol/openid-connect";

    @Bean
    public ClientRegistrationRepository clientRegistrationRepository(KeycloakProperties keycloak) {
        ClientRegistration usuarios = ClientRegistration.withRegistrationId(REGISTRO)
                .clientName("Keycloak")
                .clientId(keycloak.clientId())
                .clientSecret(keycloak.clientSecret())
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .scope("openid", "profile", "email")
                .authorizationUri(keycloak.realmPublico() + OIDC + "/auth")
                .tokenUri(keycloak.realmInterno() + OIDC + "/token")
                .jwkSetUri(keycloak.realmInterno() + OIDC + "/certs")
                .userInfoUri(keycloak.realmInterno() + OIDC + "/userinfo")
                .userNameAttributeName("preferred_username")
                .issuerUri(keycloak.realmPublico())
                .build();
        ClientRegistration servicio = ClientRegistration.withRegistrationId(REGISTRO_SERVICIO)
                .clientName("Cuenta de servicio de app-web")
                .clientId(keycloak.clientId())
                .clientSecret(keycloak.clientSecret())
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .tokenUri(keycloak.realmInterno() + OIDC + "/token")
                .build();
        return new InMemoryClientRegistrationRepository(usuarios, servicio);
    }

    @Bean
    public OAuth2AuthorizedClientService oauth2AuthorizedClientService(ClientRegistrationRepository registros) {
        return new InMemoryOAuth2AuthorizedClientService(registros);
    }

    @Bean
    public OAuth2AuthorizedClientRepository oauth2AuthorizedClientRepository(OAuth2AuthorizedClientService servicio) {
        return new AuthenticatedPrincipalOAuth2AuthorizedClientRepository(servicio);
    }

    /** Roles de la aplicación a partir del claim "roles" (mapeador de roles del realm en el cliente app-web). */
    @Bean
    public GrantedAuthoritiesMapper rolesDeKeycloak() {
        return autoridades -> {
            Set<GrantedAuthority> roles = new HashSet<>();
            for (GrantedAuthority autoridad : autoridades) {
                if (autoridad instanceof OidcUserAuthority oidc) {
                    anadirRoles(roles, oidc.getIdToken().getClaims());
                    if (oidc.getUserInfo() != null) {
                        anadirRoles(roles, oidc.getUserInfo().getClaims());
                    }
                }
            }
            return roles;
        };
    }

    private static void anadirRoles(Set<GrantedAuthority> roles, Map<String, Object> claims) {
        if (claims.get("roles") instanceof Collection<?> lista) {
            lista.stream().map(String::valueOf).filter(ROLES_APLICACION::contains)
                    .forEach(rol -> roles.add(new SimpleGrantedAuthority("ROLE_" + rol)));
        }
    }

    @Bean
    public ProveedorTokenKie proveedorTokenKie(ClientRegistrationRepository registros,
                                               OAuth2AuthorizedClientRepository autorizados) {
        DefaultOAuth2AuthorizedClientManager gestorUsuarios =
                new DefaultOAuth2AuthorizedClientManager(registros, autorizados);
        gestorUsuarios.setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder()
                .authorizationCode().refreshToken().build());
        // La cuenta de servicio guarda su token aparte (no es un usuario de la sesión)
        AuthorizedClientServiceOAuth2AuthorizedClientManager gestorServicio =
                new AuthorizedClientServiceOAuth2AuthorizedClientManager(registros,
                        new InMemoryOAuth2AuthorizedClientService(registros));
        gestorServicio.setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder()
                .clientCredentials().build());
        return new TokenKieOidc(gestorUsuarios, gestorServicio);
    }

    @Bean
    public CierreSesionKeycloak cierreSesionKeycloak(OAuth2AuthorizedClientRepository autorizados,
                                                     KeycloakProperties keycloak, RestClient.Builder rest) {
        return new CierreSesionKeycloak(autorizados, keycloak, rest.build());
    }

    /** Token del usuario autenticado con Keycloak (renovándolo si caducó) o, si no hay, el de la cuenta de servicio. */
    static class TokenKieOidc implements ProveedorTokenKie {

        private final OAuth2AuthorizedClientManager gestorUsuarios;
        private final OAuth2AuthorizedClientManager gestorServicio;

        TokenKieOidc(OAuth2AuthorizedClientManager gestorUsuarios, OAuth2AuthorizedClientManager gestorServicio) {
            this.gestorUsuarios = gestorUsuarios;
            this.gestorServicio = gestorServicio;
        }

        @Override
        public String tokenActual() {
            Authentication autenticacion = SecurityContextHolder.getContext().getAuthentication();
            if (autenticacion instanceof OAuth2AuthenticationToken usuario
                    && RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes peticion) {
                OAuth2AuthorizedClient cliente = gestorUsuarios.authorize(
                        OAuth2AuthorizeRequest.withClientRegistrationId(REGISTRO)
                                .principal(usuario)
                                .attribute(HttpServletRequest.class.getName(), peticion.getRequest())
                                .attribute(HttpServletResponse.class.getName(), peticion.getResponse())
                                .build());
                if (cliente == null) {
                    throw new IllegalStateException("Sin token de Keycloak para " + usuario.getName()
                            + ": hay que volver a iniciar sesión");
                }
                return cliente.getAccessToken().getTokenValue();
            }
            OAuth2AuthorizedClient servicio = gestorServicio.authorize(
                    OAuth2AuthorizeRequest.withClientRegistrationId(REGISTRO_SERVICIO).principal("app-web").build());
            if (servicio == null) {
                throw new IllegalStateException("Keycloak no ha emitido el token de la cuenta de servicio de app-web");
            }
            return servicio.getAccessToken().getTokenValue();
        }
    }
}

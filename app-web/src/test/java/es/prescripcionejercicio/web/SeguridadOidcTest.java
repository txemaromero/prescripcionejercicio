package es.prescripcionejercicio.web;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.OidcLoginRequestPostProcessor;
import org.springframework.test.context.TestPropertySource;

import es.prescripcionejercicio.PruebaWebBase;
import es.prescripcionejercicio.repository.UsuarioRepository;

/** Modo oidc: login con Keycloak, áreas por rol del token y usuarios gestionados en Keycloak. */
@TestPropertySource(properties = {
        "app.seguridad.modo=oidc",
        "app.keycloak.url-publica=https://idp.example.org/auth",
        "app.keycloak.url-interna=http://keycloak:8080/auth",
        "app.keycloak.client-secret=secreto-de-prueba"})
class SeguridadOidcTest extends PruebaWebBase {

    @Autowired
    private UsuarioRepository usuarios;

    private static OidcLoginRequestPostProcessor usuario(String nombre, String rol) {
        return oidcLogin().idToken(token -> token.claim("preferred_username", nombre).claim("roles", List.of(rol)))
                .authorities(new SimpleGrantedAuthority("ROLE_" + rol));
    }

    @Test
    void sinSesionSeRedirigeAlLoginDeKeycloak() throws Exception {
        mockMvc.perform(get("/tasks")).andExpect(redirectedUrl("/oauth2/authorization/keycloak"));
    }

    @Test
    void elInicioDeSesionVaALaUrlPublicaDeKeycloak() throws Exception {
        mockMvc.perform(get("/oauth2/authorization/keycloak"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", allOf(
                        startsWith("https://idp.example.org/auth/realms/prescripcion/protocol/openid-connect/auth?"),
                        containsString("client_id=app-web"),
                        containsString("scope=openid%20profile%20email"),
                        containsString("redirect_uri=http://localhost/login/oauth2/code/keycloak"))));
    }

    @Test
    void laPaginaDeLoginOfreceKeycloakEnLugarDelFormulario() throws Exception {
        mockMvc.perform(get("/login"))
                .andExpect(content().string(allOf(containsString("/oauth2/authorization/keycloak"),
                        not(containsString("name=\"password\"")))));
    }

    @Test
    void cadaRolDelTokenAterrizaEnSuAreaYNoEntraEnLasDemas() throws Exception {
        mockMvc.perform(get("/").with(usuario("medico", "MEDICO"))).andExpect(redirectedUrl("/medico"));
        mockMvc.perform(get("/fisio1").with(usuario("medico", "MEDICO"))).andExpect(status().isForbidden());
        mockMvc.perform(get("/").with(usuario("fisio2", "FISIO2"))).andExpect(redirectedUrl("/fisio2"));
    }

    @Test
    void cerrarSesionVuelveAlLogin() throws Exception {
        mockMvc.perform(post("/logout").with(usuario("medico", "MEDICO")).with(csrf()))
                .andExpect(redirectedUrl("/login?logout"));
    }

    @Test
    void losUsuariosSeGestionanEnKeycloak() throws Exception {
        mockMvc.perform(get("/admin/usuarios").with(usuario("admin", "ADMIN")))
                .andExpect(content().string(allOf(
                        containsString("https://idp.example.org/auth/admin/master/console/#/prescripcion/users"),
                        not(containsString("Cambiar contraseña")))));
        Long id = usuarios.findByUsername("fisio1").orElseThrow().getId();
        mockMvc.perform(post("/admin/usuarios/" + id + "/activo").param("activo", "false")
                        .with(usuario("admin", "ADMIN")).with(csrf()))
                .andExpect(redirectedUrl("/admin/usuarios"))
                .andExpect(flash().attribute("error", containsString("Keycloak")));
    }
}

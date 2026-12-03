package es.prescripcionejercicio.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import es.prescripcionejercicio.config.SecurityConfig;
import es.prescripcionejercicio.model.Perfil;

/** Datos comunes para las plantillas: perfil del usuario (navegación) y modo de autenticación. */
@ControllerAdvice
public class ModeloComunAdvice {

    private final boolean modoOidc;

    public ModeloComunAdvice(@Value("${app.seguridad.modo:bd}") String modo) {
        this.modoOidc = SecurityConfig.MODO_OIDC.equals(modo);
    }

    @ModelAttribute("perfilActual")
    public Perfil perfilActual(Authentication authentication) {
        return Perfil.desde(authentication).orElse(null);
    }

    /** true si el login lo hace Keycloak (SEGURIDAD_MODO=oidc). */
    @ModelAttribute("modoOidc")
    public boolean modoOidc() {
        return modoOidc;
    }
}

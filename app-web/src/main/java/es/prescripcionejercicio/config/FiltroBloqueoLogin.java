package es.prescripcionejercicio.config;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.web.filter.OncePerRequestFilter;

import es.prescripcionejercicio.service.AuditoriaService;
import es.prescripcionejercicio.service.ProteccionLoginService;

/**
 * Rechaza el envío del login (POST /login) de un usuario o una IP bloqueados por demasiados intentos fallidos,
 * sin llegar a comprobar la contraseña, y lo registra en la auditoría.
 */
public class FiltroBloqueoLogin extends OncePerRequestFilter {

    private final ProteccionLoginService proteccion;
    private final AuditoriaService auditoria;

    public FiltroBloqueoLogin(ProteccionLoginService proteccion, AuditoriaService auditoria) {
        this.proteccion = proteccion;
        this.auditoria = auditoria;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest peticion) {
        return !("POST".equals(peticion.getMethod()) && "/login".equals(ruta(peticion)));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest peticion, HttpServletResponse respuesta, FilterChain cadena)
            throws ServletException, IOException {
        String usuario = peticion.getParameter("username");
        if (proteccion.bloqueado(usuario, peticion.getRemoteAddr())) {
            auditoria.registrar(usuario, "LOGIN_BLOQUEADO", "Login rechazado por demasiados intentos fallidos");
            respuesta.sendRedirect(peticion.getContextPath() + "/login?bloqueado");
            return;
        }
        cadena.doFilter(peticion, respuesta);
    }

    static String ruta(HttpServletRequest peticion) {
        return peticion.getRequestURI().substring(peticion.getContextPath().length());
    }
}

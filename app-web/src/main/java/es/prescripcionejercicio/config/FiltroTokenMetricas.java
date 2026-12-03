package es.prescripcionejercicio.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Mejora 17: /actuator/prometheus solo con «Authorization: Bearer METRICAS_TOKEN» (la cabecera que envía
 * Prometheus con authorization.credentials_file). Sin token configurado, el endpoint queda cerrado.
 */
public class FiltroTokenMetricas extends OncePerRequestFilter {

    public static final String RUTA = "/actuator/prometheus";

    private final byte[] esperada;

    public FiltroTokenMetricas(String token) {
        this.esperada = token == null || token.isBlank() ? null
                : ("Bearer " + token.strip()).getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest peticion) {
        return !RUTA.equals(peticion.getRequestURI().substring(peticion.getContextPath().length()));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest peticion, HttpServletResponse respuesta, FilterChain cadena)
            throws ServletException, IOException {
        String cabecera = peticion.getHeader(HttpHeaders.AUTHORIZATION);
        if (esperada == null || cabecera == null
                || !MessageDigest.isEqual(esperada, cabecera.getBytes(StandardCharsets.UTF_8))) {
            respuesta.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            respuesta.sendError(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        cadena.doFilter(peticion, respuesta);
    }
}

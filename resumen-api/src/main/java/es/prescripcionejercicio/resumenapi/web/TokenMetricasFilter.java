package es.prescripcionejercicio.resumenapi.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Mejora 17: /actuator/prometheus solo con «Authorization: Bearer METRICAS_TOKEN» (la cabecera que envía
 * Prometheus con authorization.credentials_file). Sin token configurado, el endpoint queda cerrado.
 */
@Component
public class TokenMetricasFilter extends OncePerRequestFilter {

    public static final String RUTA = "/actuator/prometheus";

    private final byte[] esperada;

    public TokenMetricasFilter(@Value("${app.metricas.token:}") String token) {
        this.esperada = token.isBlank() ? null : ("Bearer " + token.strip()).getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !RUTA.equals(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain cadena)
            throws ServletException, IOException {
        String cabecera = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (esperada == null || cabecera == null
                || !MessageDigest.isEqual(esperada, cabecera.getBytes(StandardCharsets.UTF_8))) {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        cadena.doFilter(request, response);
    }
}

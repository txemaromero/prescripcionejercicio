package es.prescripcionejercicio.resumenapi.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Solo app-web puede usar /api/**: la petición debe llevar la cabecera X-API-Key con la clave compartida
 * (RESUMEN_API_KEY). Sin clave configurada no se exige (modo desarrollo) y se avisa al arrancar.
 */
@Component
public class ClaveApiFilter extends OncePerRequestFilter {

    public static final String CABECERA = "X-API-Key";

    private static final Logger log = LoggerFactory.getLogger(ClaveApiFilter.class);

    private final byte[] clave;

    public ClaveApiFilter(@Value("${resumen.api.clave:}") String clave) {
        this.clave = clave.getBytes(StandardCharsets.UTF_8);
        if (clave.isBlank()) {
            log.warn("RESUMEN_API_KEY no configurada: la API de resúmenes no exige clave");
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return clave.length == 0 || !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain cadena)
            throws ServletException, IOException {
        String recibida = request.getHeader(CABECERA);
        // Comparación en tiempo constante
        if (recibida == null || !MessageDigest.isEqual(clave, recibida.getBytes(StandardCharsets.UTF_8))) {
            response.sendError(HttpStatus.UNAUTHORIZED.value(), "Clave de API no válida");
            return;
        }
        cadena.doFilter(request, response);
    }
}

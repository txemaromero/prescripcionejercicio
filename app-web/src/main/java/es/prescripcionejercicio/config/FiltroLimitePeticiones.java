package es.prescripcionejercicio.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

import es.prescripcionejercicio.service.LimitePeticionesService;

/**
 * Aplica el límite de peticiones por IP a las rutas públicas con token. Al superarlo responde 429 con la
 * cabecera Retry-After y una página que indica cuánto esperar.
 */
public class FiltroLimitePeticiones extends OncePerRequestFilter {

    /** Rutas públicas (sin sesión) que reciben un token en la URL. */
    static final List<String> RUTAS_PUBLICAS = List.of("/respuesta/", "/entrenamiento/resumen/");

    private final LimitePeticionesService limite;

    public FiltroLimitePeticiones(LimitePeticionesService limite) {
        this.limite = limite;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest peticion) {
        return rutaPublica(peticion).isEmpty();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest peticion, HttpServletResponse respuesta, FilterChain cadena)
            throws ServletException, IOException {
        String ruta = rutaPublica(peticion).orElseThrow();
        OptionalLong espera = limite.comprobar(peticion.getRemoteAddr(), ruta.substring(0, ruta.length() - 1));
        if (espera.isEmpty()) {
            cadena.doFilter(peticion, respuesta);
            return;
        }
        respuesta.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        respuesta.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(espera.getAsLong()));
        respuesta.setContentType("text/html;charset=UTF-8");
        respuesta.setCharacterEncoding(StandardCharsets.UTF_8.name());
        respuesta.getWriter().write("""
                <!DOCTYPE html>
                <html lang="es">
                <head><meta charset="UTF-8"><title>Demasiadas peticiones</title>
                <link rel="stylesheet" href="%s/css/styles.css"></head>
                <body><main class="contenedor">
                <h1>Demasiadas peticiones</h1>
                <p>Se han recibido demasiadas peticiones desde tu conexión en poco tiempo.
                Vuelve a intentarlo dentro de %d segundos.</p>
                </main></body>
                </html>
                """.formatted(peticion.getContextPath(), espera.getAsLong()));
    }

    private static Optional<String> rutaPublica(HttpServletRequest peticion) {
        String ruta = FiltroBloqueoLogin.ruta(peticion);
        return RUTAS_PUBLICAS.stream().filter(ruta::startsWith).findFirst();
    }
}

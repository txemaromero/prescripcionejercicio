package es.prescripcionejercicio.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.web.authentication.WebAuthenticationDetails;
import org.springframework.stereotype.Service;

/**
 * Bloqueo temporal del login por intentos fallidos: por usuario (adivinar su contraseña) y por IP (probar muchos
 * usuarios desde el mismo origen). Mientras dura el bloqueo, el login se rechaza sin comprobar la contraseña.
 * En memoria: se pierde al reiniciar y cada instancia lleva su cuenta.
 */
@Service
public class ProteccionLoginService {

    private final Clock reloj;
    private final int maxFallosUsuario;
    private final int maxFallosIp;
    private final Duration bloqueo;
    private final ContadorVentana fallosPorUsuario;
    private final ContadorVentana fallosPorIp;
    private final Map<String, Instant> bloqueos = new ConcurrentHashMap<>();

    public ProteccionLoginService(Clock reloj,
            @Value("${app.seguridad.login.max-fallos:5}") int maxFallosUsuario,
            @Value("${app.seguridad.login.max-fallos-ip:20}") int maxFallosIp,
            @Value("${app.seguridad.login.bloqueo-minutos:15}") long minutosBloqueo) {
        this.reloj = reloj;
        this.maxFallosUsuario = maxFallosUsuario;
        this.maxFallosIp = maxFallosIp;
        this.bloqueo = Duration.ofMinutes(minutosBloqueo);
        // Los fallos se cuentan en una ventana igual a la duración del bloqueo
        this.fallosPorUsuario = new ContadorVentana(reloj, bloqueo);
        this.fallosPorIp = new ContadorVentana(reloj, bloqueo);
    }

    /** {@code true} si el usuario o la IP tienen un bloqueo vigente. */
    public boolean bloqueado(String usuario, String ip) {
        return vigente(claveUsuario(usuario)) || (ip != null && vigente(claveIp(ip)));
    }

    @EventListener
    public void loginFallido(AbstractAuthenticationFailureEvent evento) {
        String ip = evento.getAuthentication().getDetails() instanceof WebAuthenticationDetails detalles
                ? detalles.getRemoteAddress() : null;
        registrarFallo(String.valueOf(evento.getAuthentication().getPrincipal()), ip);
    }

    /** Un login correcto reinicia los fallos de ese usuario (no los de su IP). */
    @EventListener
    public void loginCorrecto(AuthenticationSuccessEvent evento) {
        fallosPorUsuario.olvidar(normalizar(evento.getAuthentication().getName()));
    }

    @Scheduled(fixedDelayString = "${app.seguridad.limpieza-ms:300000}")
    public void limpiar() {
        fallosPorUsuario.limpiar();
        fallosPorIp.limpiar();
        Instant ahora = reloj.instant();
        bloqueos.values().removeIf(hasta -> !ahora.isBefore(hasta));
    }

    private void registrarFallo(String usuario, String ip) {
        String nombre = normalizar(usuario);
        if (fallosPorUsuario.sumar(nombre) >= maxFallosUsuario) {
            bloquear(claveUsuario(usuario));
            fallosPorUsuario.olvidar(nombre);
        }
        if (ip != null && fallosPorIp.sumar(ip) >= maxFallosIp) {
            bloquear(claveIp(ip));
            fallosPorIp.olvidar(ip);
        }
    }

    private void bloquear(String clave) {
        bloqueos.put(clave, reloj.instant().plus(bloqueo));
    }

    private boolean vigente(String clave) {
        Instant hasta = bloqueos.get(clave);
        if (hasta == null) {
            return false;
        }
        if (reloj.instant().isBefore(hasta)) {
            return true;
        }
        bloqueos.remove(clave, hasta);
        return false;
    }

    private static String claveUsuario(String usuario) {
        return "usuario:" + normalizar(usuario);
    }

    private static String claveIp(String ip) {
        return "ip:" + ip;
    }

    private static String normalizar(String usuario) {
        return usuario == null ? "" : usuario.trim().toLowerCase(Locale.ROOT);
    }
}

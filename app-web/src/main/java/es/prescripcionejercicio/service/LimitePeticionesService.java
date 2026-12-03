package es.prescripcionejercicio.service;

import java.time.Clock;
import java.time.Duration;
import java.util.OptionalLong;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Límite de peticiones por IP y minuto a las rutas públicas con token (respuesta a la cita y resumen del
 * entrenamiento): frena la búsqueda de tokens por fuerza bruta y el abuso de esas páginas. En memoria.
 */
@Service
public class LimitePeticionesService {

    private final int maxPorMinuto;
    private final ContadorVentana peticiones;
    private final AuditoriaService auditoria;

    public LimitePeticionesService(Clock reloj, AuditoriaService auditoria,
            @Value("${app.seguridad.publico.max-peticiones-minuto:30}") int maxPorMinuto) {
        this.maxPorMinuto = maxPorMinuto;
        this.auditoria = auditoria;
        this.peticiones = new ContadorVentana(reloj, Duration.ofMinutes(1));
    }

    /**
     * Cuenta la petición de la IP a una ruta pública. Si supera el límite, devuelve los segundos que debe
     * esperar; si no, vacío. El primer exceso de cada minuto queda en la auditoría (sin el token).
     */
    public OptionalLong comprobar(String ip, String ruta) {
        int cuenta = peticiones.sumar(ip);
        if (cuenta <= maxPorMinuto) {
            return OptionalLong.empty();
        }
        if (cuenta == maxPorMinuto + 1) {
            auditoria.registrar(AuditoriaService.ANONIMO, "LIMITE_PETICIONES",
                    "Más de " + maxPorMinuto + " peticiones por minuto a " + ruta);
        }
        return OptionalLong.of(peticiones.segundosRestantes(ip));
    }

    @Scheduled(fixedDelayString = "${app.seguridad.limpieza-ms:300000}")
    public void limpiar() {
        peticiones.limpiar();
    }
}

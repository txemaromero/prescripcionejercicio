package es.prescripcionejercicio.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cuenta sucesos por clave (usuario, IP...) en ventanas fijas de tiempo. Vive en memoria: cada instancia de la
 * aplicación lleva su propia cuenta y se pierde al reiniciarla.
 */
public class ContadorVentana {

    private record Ventana(Instant inicio, int cuenta) {
    }

    private final Map<String, Ventana> ventanas = new ConcurrentHashMap<>();
    private final Clock reloj;
    private final Duration duracion;

    public ContadorVentana(Clock reloj, Duration duracion) {
        this.reloj = reloj;
        this.duracion = duracion;
    }

    /** Suma un suceso a la ventana vigente de la clave (abre otra si la anterior terminó) y devuelve la cuenta. */
    public int sumar(String clave) {
        Instant ahora = reloj.instant();
        return ventanas.compute(clave, (k, ventana) -> ventana == null || terminada(ventana, ahora)
                ? new Ventana(ahora, 1)
                : new Ventana(ventana.inicio(), ventana.cuenta() + 1)).cuenta();
    }

    /** Segundos (redondeados hacia arriba) que faltan para que termine la ventana vigente de la clave. */
    public long segundosRestantes(String clave) {
        Ventana ventana = ventanas.get(clave);
        if (ventana == null) {
            return 0;
        }
        long milisegundos = Duration.between(reloj.instant(), ventana.inicio().plus(duracion)).toMillis();
        return Math.max(1, (milisegundos + 999) / 1000);
    }

    public void olvidar(String clave) {
        ventanas.remove(clave);
    }

    /** Elimina las ventanas terminadas, para que el mapa no crezca con claves que ya no se usan. */
    public void limpiar() {
        Instant ahora = reloj.instant();
        ventanas.values().removeIf(ventana -> terminada(ventana, ahora));
    }

    private boolean terminada(Ventana ventana, Instant ahora) {
        return !ahora.isBefore(ventana.inicio().plus(duracion));
    }
}

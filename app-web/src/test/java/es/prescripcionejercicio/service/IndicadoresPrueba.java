package es.prescripcionejercicio.service;

import java.time.Duration;

/** Acceso de las pruebas al formato de las duraciones (de paquete en IndicadoresService). */
public final class IndicadoresPrueba {

    private IndicadoresPrueba() {
    }

    public static String formatear(Duration duracion) {
        return IndicadoresService.formatear(duracion);
    }
}

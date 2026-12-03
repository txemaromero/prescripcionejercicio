package es.prescripcionejercicio.service;

import java.time.LocalDate;

/** Acceso de las pruebas al cálculo de sesiones previstas (de paquete en AdherenciaService). */
public final class AdherenciaPrueba {

    private AdherenciaPrueba() {
    }

    public static int previstas(LocalDate inicio, LocalDate hoy, Integer frecuencia, Integer duracion) {
        return AdherenciaService.previstas(inicio, hoy, frecuencia, duracion);
    }
}

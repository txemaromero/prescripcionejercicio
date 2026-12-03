package es.prescripcionejercicio;

/**
 * Nivel observado en la evaluación física (movilidad, equilibrio, fuerza).
 */
public enum NivelFisico {

    BAJO("Bajo"),
    MEDIO("Medio"),
    ALTO("Alto");

    private final String etiqueta;

    NivelFisico(String etiqueta) {
        this.etiqueta = etiqueta;
    }

    /** Texto visible en la interfaz. */
    public String getEtiqueta() {
        return etiqueta;
    }
}

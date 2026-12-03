package es.prescripcionejercicio;

/**
 * Riesgo cardiovascular estimado por el médico.
 */
public enum RiesgoCardiovascular {

    BAJO("Bajo"),
    MODERADO("Moderado"),
    ALTO("Alto");

    private final String etiqueta;

    RiesgoCardiovascular(String etiqueta) {
        this.etiqueta = etiqueta;
    }

    /** Texto visible en la interfaz. */
    public String getEtiqueta() {
        return etiqueta;
    }
}

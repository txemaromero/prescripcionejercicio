package es.prescripcionejercicio;

/**
 * Nivel de actividad física habitual del paciente.
 */
public enum NivelActividad {

    SEDENTARIO("Sedentario"),
    LIGERO("Ligero"),
    MODERADO("Moderado"),
    ALTO("Alto");

    private final String etiqueta;

    NivelActividad(String etiqueta) {
        this.etiqueta = etiqueta;
    }

    /** Texto visible en la interfaz. */
    public String getEtiqueta() {
        return etiqueta;
    }
}

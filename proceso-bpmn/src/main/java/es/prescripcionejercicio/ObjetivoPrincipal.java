package es.prescripcionejercicio;

/**
 * Objetivo principal indicado en la evaluación médica.
 */
public enum ObjetivoPrincipal {

    REHABILITACION("Rehabilitación"),
    FUERZA("Ganancia de fuerza"),
    MOVILIDAD("Mejora de la movilidad"),
    RESISTENCIA("Mejora de la resistencia"),
    PERDIDA_PESO("Pérdida de peso"),
    SALUD_GENERAL("Salud general");

    private final String etiqueta;

    ObjetivoPrincipal(String etiqueta) {
        this.etiqueta = etiqueta;
    }

    /** Texto visible en la interfaz. */
    public String getEtiqueta() {
        return etiqueta;
    }
}

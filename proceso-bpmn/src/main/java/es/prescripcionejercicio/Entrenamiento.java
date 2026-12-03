package es.prescripcionejercicio;

import java.io.Serializable;

/**
 * Programa de entrenamiento diseñado por el fisioterapeuta de entrenamiento.
 * Los ejercicios seleccionados se guardan como texto, un nombre por línea.
 */
public class Entrenamiento implements Serializable {

    private static final long serialVersionUID = 1L;

    private String nombrePlan;
    private String indicacionesGenerales;
    private String observacionesEntrenador;
    private String ejerciciosSeleccionados;

    public Entrenamiento() {
    }

    public String getNombrePlan() {
        return nombrePlan;
    }

    public void setNombrePlan(String nombrePlan) {
        this.nombrePlan = nombrePlan;
    }

    public String getIndicacionesGenerales() {
        return indicacionesGenerales;
    }

    public void setIndicacionesGenerales(String indicacionesGenerales) {
        this.indicacionesGenerales = indicacionesGenerales;
    }

    public String getObservacionesEntrenador() {
        return observacionesEntrenador;
    }

    public void setObservacionesEntrenador(String observacionesEntrenador) {
        this.observacionesEntrenador = observacionesEntrenador;
    }

    public String getEjerciciosSeleccionados() {
        return ejerciciosSeleccionados;
    }

    public void setEjerciciosSeleccionados(String ejerciciosSeleccionados) {
        this.ejerciciosSeleccionados = ejerciciosSeleccionados;
    }

}

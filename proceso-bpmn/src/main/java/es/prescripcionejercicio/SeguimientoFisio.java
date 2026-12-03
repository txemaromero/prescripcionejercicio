package es.prescripcionejercicio;

import java.io.Serializable;

/**
 * Seguimiento fisioterapéutico del paciente.
 */
public class SeguimientoFisio implements Serializable {

    private static final long serialVersionUID = 1L;

    private Integer dolorActual;
    private Integer adherencia;
    private String evolucion;
    private String incidencias;
    private String observaciones;
    private Boolean requiereSeguimientoMedico;
    private Boolean cambiaPrescripcion;

    public SeguimientoFisio() {
    }

    public Integer getDolorActual() {
        return dolorActual;
    }

    public void setDolorActual(Integer dolorActual) {
        this.dolorActual = dolorActual;
    }

    public Integer getAdherencia() {
        return adherencia;
    }

    public void setAdherencia(Integer adherencia) {
        this.adherencia = adherencia;
    }

    public String getEvolucion() {
        return evolucion;
    }

    public void setEvolucion(String evolucion) {
        this.evolucion = evolucion;
    }

    public String getIncidencias() {
        return incidencias;
    }

    public void setIncidencias(String incidencias) {
        this.incidencias = incidencias;
    }

    public String getObservaciones() {
        return observaciones;
    }

    public void setObservaciones(String observaciones) {
        this.observaciones = observaciones;
    }

    public Boolean getRequiereSeguimientoMedico() {
        return requiereSeguimientoMedico;
    }

    public void setRequiereSeguimientoMedico(Boolean requiereSeguimientoMedico) {
        this.requiereSeguimientoMedico = requiereSeguimientoMedico;
    }

    public Boolean getCambiaPrescripcion() {
        return cambiaPrescripcion;
    }

    public void setCambiaPrescripcion(Boolean cambiaPrescripcion) {
        this.cambiaPrescripcion = cambiaPrescripcion;
    }

}

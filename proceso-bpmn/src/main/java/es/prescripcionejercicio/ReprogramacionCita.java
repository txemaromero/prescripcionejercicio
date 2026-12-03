package es.prescripcionejercicio;

import java.io.Serializable;

/**
 * Resultado de la tarea "Reprogramar cita" (subproceso de reprogramación): una nueva propuesta de cita o, desde la
 * mejora 10 (el paciente canceló o no acudió), el cierre del caso con su motivo, que termina el proceso.
 * La fecha se guarda como texto ISO-8601 local (aaaa-MM-ddTHH:mm), igual que la envía el formulario.
 */
public class ReprogramacionCita implements Serializable {

    private static final long serialVersionUID = 1L;

    private String fechaCita;
    private String observaciones;
    private Boolean cerrarCaso;
    private String motivoCierre;

    public ReprogramacionCita() {
    }

    public String getFechaCita() {
        return fechaCita;
    }

    public void setFechaCita(String fechaCita) {
        this.fechaCita = fechaCita;
    }

    public String getObservaciones() {
        return observaciones;
    }

    public void setObservaciones(String observaciones) {
        this.observaciones = observaciones;
    }

    public Boolean getCerrarCaso() {
        return cerrarCaso;
    }

    public void setCerrarCaso(Boolean cerrarCaso) {
        this.cerrarCaso = cerrarCaso;
    }

    public String getMotivoCierre() {
        return motivoCierre;
    }

    public void setMotivoCierre(String motivoCierre) {
        this.motivoCierre = motivoCierre;
    }

}

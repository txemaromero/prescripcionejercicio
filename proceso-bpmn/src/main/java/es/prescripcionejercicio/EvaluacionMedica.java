package es.prescripcionejercicio;

import java.io.Serializable;

/**
 * Evaluación médica inicial: datos del paciente, información clínica, riesgo y restricciones.
 */
public class EvaluacionMedica implements Serializable {

    private static final long serialVersionUID = 1L;

    private String nombre;
    private String apellidos;
    private Integer edad;
    private String email;
    private String patologias;
    private Double peso;
    private Double altura;
    private String tensionArterial;
    private Integer frecuenciaCardiacaReposo;
    private String medicacionActual;
    private NivelActividad nivelActividad;
    private RiesgoCardiovascular riesgoCardiovascular;
    private Integer dolorActual;
    private String zonaDolor;
    private String contraindicaciones;
    private ObjetivoPrincipal objetivoPrincipal;
    private Boolean necesitaRevisionFisio;
    /** Mejora 11: fecha de la cita con fisioterapia (ISO-8601 local aaaa-MM-ddTHH:mm), opcional. */
    private String fechaCitaFisio;

    public EvaluacionMedica() {
    }

    public String getNombre() {
        return nombre;
    }

    public void setNombre(String nombre) {
        this.nombre = nombre;
    }

    public String getApellidos() {
        return apellidos;
    }

    public void setApellidos(String apellidos) {
        this.apellidos = apellidos;
    }

    public Integer getEdad() {
        return edad;
    }

    public void setEdad(Integer edad) {
        this.edad = edad;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPatologias() {
        return patologias;
    }

    public void setPatologias(String patologias) {
        this.patologias = patologias;
    }

    public Double getPeso() {
        return peso;
    }

    public void setPeso(Double peso) {
        this.peso = peso;
    }

    public Double getAltura() {
        return altura;
    }

    public void setAltura(Double altura) {
        this.altura = altura;
    }

    public String getTensionArterial() {
        return tensionArterial;
    }

    public void setTensionArterial(String tensionArterial) {
        this.tensionArterial = tensionArterial;
    }

    public Integer getFrecuenciaCardiacaReposo() {
        return frecuenciaCardiacaReposo;
    }

    public void setFrecuenciaCardiacaReposo(Integer frecuenciaCardiacaReposo) {
        this.frecuenciaCardiacaReposo = frecuenciaCardiacaReposo;
    }

    public String getMedicacionActual() {
        return medicacionActual;
    }

    public void setMedicacionActual(String medicacionActual) {
        this.medicacionActual = medicacionActual;
    }

    public NivelActividad getNivelActividad() {
        return nivelActividad;
    }

    public void setNivelActividad(NivelActividad nivelActividad) {
        this.nivelActividad = nivelActividad;
    }

    public RiesgoCardiovascular getRiesgoCardiovascular() {
        return riesgoCardiovascular;
    }

    public void setRiesgoCardiovascular(RiesgoCardiovascular riesgoCardiovascular) {
        this.riesgoCardiovascular = riesgoCardiovascular;
    }

    public Integer getDolorActual() {
        return dolorActual;
    }

    public void setDolorActual(Integer dolorActual) {
        this.dolorActual = dolorActual;
    }

    public String getZonaDolor() {
        return zonaDolor;
    }

    public void setZonaDolor(String zonaDolor) {
        this.zonaDolor = zonaDolor;
    }

    public String getContraindicaciones() {
        return contraindicaciones;
    }

    public void setContraindicaciones(String contraindicaciones) {
        this.contraindicaciones = contraindicaciones;
    }

    public ObjetivoPrincipal getObjetivoPrincipal() {
        return objetivoPrincipal;
    }

    public void setObjetivoPrincipal(ObjetivoPrincipal objetivoPrincipal) {
        this.objetivoPrincipal = objetivoPrincipal;
    }

    public Boolean getNecesitaRevisionFisio() {
        return necesitaRevisionFisio;
    }

    public void setNecesitaRevisionFisio(Boolean necesitaRevisionFisio) {
        this.necesitaRevisionFisio = necesitaRevisionFisio;
    }

    public String getFechaCitaFisio() {
        return fechaCitaFisio;
    }

    public void setFechaCitaFisio(String fechaCitaFisio) {
        this.fechaCitaFisio = fechaCitaFisio;
    }

}

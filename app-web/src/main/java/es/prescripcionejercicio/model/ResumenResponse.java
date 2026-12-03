package es.prescripcionejercicio.model;

import java.time.LocalDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnore;

/** Resumen devuelto por resumen-api (también se muestra en resumen_entrenamiento.html). */
public class ResumenResponse {

    private Long id;
    private Long processInstanceId;
    private String nombrePaciente;
    private String apellidosPaciente;
    private String emailPaciente;
    private String nombrePlan;
    private Integer duracionSemanas;
    private Integer frecuenciaSemanal;
    private String indicacionesGenerales;
    private String observacionesEntrenador;
    private String ejerciciosSeleccionados;
    private String tokenAcceso;
    private LocalDateTime fechaCreacion;
    private Integer version;
    private Integer ultimaVersion;
    private String tokenUltimaVersion;

    /** Ejercicios seleccionados, uno por elemento. */
    @JsonIgnore
    public List<String> getListaEjercicios() {
        return TextoMultilinea.lineas(ejerciciosSeleccionados);
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getProcessInstanceId() {
        return processInstanceId;
    }

    public void setProcessInstanceId(Long processInstanceId) {
        this.processInstanceId = processInstanceId;
    }

    public String getNombrePaciente() {
        return nombrePaciente;
    }

    public void setNombrePaciente(String nombrePaciente) {
        this.nombrePaciente = nombrePaciente;
    }

    public String getApellidosPaciente() {
        return apellidosPaciente;
    }

    public void setApellidosPaciente(String apellidosPaciente) {
        this.apellidosPaciente = apellidosPaciente;
    }

    public String getEmailPaciente() {
        return emailPaciente;
    }

    public void setEmailPaciente(String emailPaciente) {
        this.emailPaciente = emailPaciente;
    }

    public String getNombrePlan() {
        return nombrePlan;
    }

    public void setNombrePlan(String nombrePlan) {
        this.nombrePlan = nombrePlan;
    }

    public Integer getDuracionSemanas() {
        return duracionSemanas;
    }

    public void setDuracionSemanas(Integer duracionSemanas) {
        this.duracionSemanas = duracionSemanas;
    }

    public Integer getFrecuenciaSemanal() {
        return frecuenciaSemanal;
    }

    public void setFrecuenciaSemanal(Integer frecuenciaSemanal) {
        this.frecuenciaSemanal = frecuenciaSemanal;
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

    public String getTokenAcceso() {
        return tokenAcceso;
    }

    public void setTokenAcceso(String tokenAcceso) {
        this.tokenAcceso = tokenAcceso;
    }

    public LocalDateTime getFechaCreacion() {
        return fechaCreacion;
    }

    public void setFechaCreacion(LocalDateTime fechaCreacion) {
        this.fechaCreacion = fechaCreacion;
    }

    /** Versión del entrenamiento en su instancia (1 si resumen-api no la informa). */
    public Integer getVersion() {
        return version == null ? 1 : version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    public Integer getUltimaVersion() {
        return ultimaVersion == null ? getVersion() : ultimaVersion;
    }

    public void setUltimaVersion(Integer ultimaVersion) {
        this.ultimaVersion = ultimaVersion;
    }

    /** Token de la versión vigente cuando este resumen ha quedado sustituido (null si es la vigente). */
    public String getTokenUltimaVersion() {
        return tokenUltimaVersion;
    }

    public void setTokenUltimaVersion(String tokenUltimaVersion) {
        this.tokenUltimaVersion = tokenUltimaVersion;
    }

    @JsonIgnore
    public boolean isHayVersionMasReciente() {
        return tokenUltimaVersion != null && !tokenUltimaVersion.isBlank();
    }
}

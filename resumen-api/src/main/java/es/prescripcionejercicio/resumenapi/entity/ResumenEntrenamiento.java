package es.prescripcionejercicio.resumenapi.entity;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Resumen publicado de un entrenamiento. process_instance_id relaciona lógicamente el registro
 * con la instancia BPMN de KIE Server (no es clave foránea).
 */
@Entity
@Table(name = "resumen_entrenamiento")
@EntityListeners(HuellaEmail.class)
public class ResumenEntrenamiento {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "process_instance_id", nullable = false)
    private Long processInstanceId;

    // Datos del paciente y del plan cifrados en reposo (DatoCifrado); emailHash permite buscarlos sin descifrar
    @Convert(converter = DatoCifrado.class)
    @Column(name = "nombre_paciente", nullable = false, columnDefinition = "text")
    private String nombrePaciente;

    @Convert(converter = DatoCifrado.class)
    @Column(name = "apellidos_paciente", nullable = false, columnDefinition = "text")
    private String apellidosPaciente;

    @Convert(converter = DatoCifrado.class)
    @Column(name = "email_paciente", columnDefinition = "text")
    private String emailPaciente;

    @Column(name = "email_hash", length = 64)
    private String emailHash;

    @Convert(converter = DatoCifrado.class)
    @Column(name = "nombre_plan", nullable = false, columnDefinition = "text")
    private String nombrePlan;

    @Column(name = "duracion_semanas", nullable = false)
    private Integer duracionSemanas;

    @Column(name = "frecuencia_semanal", nullable = false)
    private Integer frecuenciaSemanal;

    @Convert(converter = DatoCifrado.class)
    @Column(name = "indicaciones_generales", columnDefinition = "text")
    private String indicacionesGenerales;

    @Convert(converter = DatoCifrado.class)
    @Column(name = "observaciones_entrenador", columnDefinition = "text")
    private String observacionesEntrenador;

    @Convert(converter = DatoCifrado.class)
    @Column(name = "ejercicios_seleccionados", columnDefinition = "text")
    private String ejerciciosSeleccionados;

    @Column(name = "token_acceso", nullable = false, unique = true, length = 36)
    private String tokenAcceso;

    @Column(name = "fecha_creacion", nullable = false)
    private LocalDateTime fechaCreacion;

    /** Fin de validez del enlace del paciente (null en registros anteriores a la caducidad: sin límite). */
    @Column(name = "fecha_expiracion")
    private LocalDateTime fechaExpiracion;

    /** Fecha de revocación del enlace (null si sigue vigente). */
    @Column(name = "fecha_revocacion")
    private LocalDateTime fechaRevocacion;

    /**
     * Versión del entrenamiento dentro de su instancia del proceso: cada nueva publicación (tras un cambio
     * de prescripción) suma una. null en registros anteriores al versionado, que cuentan como versión 1.
     */
    @Column(name = "version")
    private Integer version;

    public int getVersion() {
        return version == null ? 1 : version;
    }

    public void setVersion(int version) {
        this.version = version;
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

    public LocalDateTime getFechaExpiracion() {
        return fechaExpiracion;
    }

    public void setFechaExpiracion(LocalDateTime fechaExpiracion) {
        this.fechaExpiracion = fechaExpiracion;
    }

    public LocalDateTime getFechaRevocacion() {
        return fechaRevocacion;
    }

    public void setFechaRevocacion(LocalDateTime fechaRevocacion) {
        this.fechaRevocacion = fechaRevocacion;
    }

    public String getEmailHash() {
        return emailHash;
    }

    public void setEmailHash(String emailHash) {
        this.emailHash = emailHash;
    }

    /** El enlace ya no da acceso: revocado o caducado. */
    public boolean isNoDisponible(LocalDateTime ahora) {
        return fechaRevocacion != null || (fechaExpiracion != null && ahora.isAfter(fechaExpiracion));
    }
}

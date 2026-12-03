package es.prescripcionejercicio.entity;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.DynamicUpdate;

/**
 * Notificación de cita enviada al paciente. process_instance_id relaciona lógicamente el registro con la
 * instancia de KIE Server (no es clave foránea).
 *
 * <p>Cada actualización escribe solo las columnas que cambia ({@code @DynamicUpdate}): el consumidor de Kafka marca
 * el envío justo después de entregar el correo y el paciente puede responder desde ese correo a la vez; con la fila
 * completa, la transacción que terminara la última devolvía a la otra columna su valor anterior.
 */
@Entity
@Table(name = "email_envio")
@EntityListeners(HuellaEmail.class)
@DynamicUpdate
public class EmailEnvio {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "process_instance_id", nullable = false)
    private Long processInstanceId;

    // Datos personales cifrados en reposo (DatoCifrado); emailHash permite buscarlos sin descifrar
    @Convert(converter = DatoCifrado.class)
    @Column(name = "nombre_paciente", columnDefinition = "text")
    private String nombrePaciente;

    @Convert(converter = DatoCifrado.class)
    @Column(name = "apellidos_paciente", columnDefinition = "text")
    private String apellidosPaciente;

    @Convert(converter = DatoCifrado.class)
    @Column(name = "email_destino", nullable = false, columnDefinition = "text")
    private String emailDestino;

    @Column(name = "email_hash", length = 64)
    private String emailHash;

    /** null en los registros anteriores a la mejora 13.6, que siempre eran de cita. */
    @Enumerated(EnumType.STRING)
    @Column(name = "tipo", length = 20)
    private TipoNotificacion tipo;

    /** Token de acceso al resumen publicado en resumen-api (solo en las notificaciones RESUMEN). */
    @Column(name = "token_resumen", length = 36)
    private String tokenResumen;

    @Enumerated(EnumType.STRING)
    @Column(name = "estado_envio", nullable = false, length = 20)
    private EstadoEnvio estadoEnvio;

    @Enumerated(EnumType.STRING)
    @Column(name = "estado_respuesta", nullable = false, length = 30)
    private EstadoRespuesta estadoRespuesta;

    @Column(name = "token_respuesta", nullable = false, unique = true, length = 36)
    private String tokenRespuesta;

    @Column(name = "error_detalle", length = 2000)
    private String errorDetalle;

    @Column(name = "fecha_creacion", nullable = false)
    private LocalDateTime fechaCreacion;

    @Column(name = "fecha_envio")
    private LocalDateTime fechaEnvio;

    @Column(name = "fecha_respuesta")
    private LocalDateTime fechaRespuesta;

    /** Fin de validez del enlace de respuesta (null en registros anteriores a la caducidad: sin límite). */
    @Column(name = "fecha_expiracion")
    private LocalDateTime fechaExpiracion;

    /** El enlace deja de valer cuando se sustituye por una nueva propuesta de cita (null = no revocado). */
    @Column(name = "revocado")
    private Boolean revocado;

    /** Envíos SMTP fallidos (cada reintento del consumidor Kafka suma uno; null = ninguno). */
    @Column(name = "intentos")
    private Integer intentos;

    /** Fecha propuesta al reprogramar la cita (null en la notificación inicial, que no la incluye). */
    @Column(name = "fecha_cita")
    private LocalDateTime fechaCita;

    @Convert(converter = DatoCifrado.class)
    @Column(name = "observaciones_cita", columnDefinition = "text")
    private String observacionesCita;

    /**
     * Momento en que se entregó a KIE Server la señal SolicitudNuevaCita (solo si el paciente pidió otra
     * fecha); null mientras esté pendiente. Evita abrir dos reprogramaciones por la misma respuesta.
     */
    @Column(name = "fecha_senal")
    private LocalDateTime fechaSenal;

    /** Veces que la tarea periódica ha vuelto a publicar la notificación tras quedar en ERROR. */
    @Column(name = "republicaciones")
    private Integer republicaciones;

    /** Mejora 9: recordatorios enviados de esta invitación (temporizador del proceso; null = ninguno). */
    @Column(name = "recordatorios")
    private Integer recordatorios;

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

    public String getEmailDestino() {
        return emailDestino;
    }

    public void setEmailDestino(String emailDestino) {
        this.emailDestino = emailDestino;
    }

    public EstadoEnvio getEstadoEnvio() {
        return estadoEnvio;
    }

    public void setEstadoEnvio(EstadoEnvio estadoEnvio) {
        this.estadoEnvio = estadoEnvio;
    }

    public EstadoRespuesta getEstadoRespuesta() {
        return estadoRespuesta;
    }

    public void setEstadoRespuesta(EstadoRespuesta estadoRespuesta) {
        this.estadoRespuesta = estadoRespuesta;
    }

    public String getTokenRespuesta() {
        return tokenRespuesta;
    }

    public void setTokenRespuesta(String tokenRespuesta) {
        this.tokenRespuesta = tokenRespuesta;
    }

    public String getErrorDetalle() {
        return errorDetalle;
    }

    public void setErrorDetalle(String errorDetalle) {
        this.errorDetalle = errorDetalle;
    }

    public LocalDateTime getFechaCreacion() {
        return fechaCreacion;
    }

    public void setFechaCreacion(LocalDateTime fechaCreacion) {
        this.fechaCreacion = fechaCreacion;
    }

    public LocalDateTime getFechaEnvio() {
        return fechaEnvio;
    }

    public void setFechaEnvio(LocalDateTime fechaEnvio) {
        this.fechaEnvio = fechaEnvio;
    }

    public LocalDateTime getFechaRespuesta() {
        return fechaRespuesta;
    }

    public void setFechaRespuesta(LocalDateTime fechaRespuesta) {
        this.fechaRespuesta = fechaRespuesta;
    }

    public LocalDateTime getFechaExpiracion() {
        return fechaExpiracion;
    }

    public void setFechaExpiracion(LocalDateTime fechaExpiracion) {
        this.fechaExpiracion = fechaExpiracion;
    }

    public boolean isRevocado() {
        return Boolean.TRUE.equals(revocado);
    }

    public void setRevocado(boolean revocado) {
        this.revocado = revocado;
    }

    public int getIntentos() {
        return intentos == null ? 0 : intentos;
    }

    public void setIntentos(int intentos) {
        this.intentos = intentos;
    }

    public int getRecordatorios() {
        return recordatorios == null ? 0 : recordatorios;
    }

    public void setRecordatorios(int recordatorios) {
        this.recordatorios = recordatorios;
    }

    public int getRepublicaciones() {
        return republicaciones == null ? 0 : republicaciones;
    }

    public void setRepublicaciones(int republicaciones) {
        this.republicaciones = republicaciones;
    }

    public TipoNotificacion getTipo() {
        return tipo == null ? TipoNotificacion.CITA : tipo;
    }

    public void setTipo(TipoNotificacion tipo) {
        this.tipo = tipo;
    }

    public String getTokenResumen() {
        return tokenResumen;
    }

    public void setTokenResumen(String tokenResumen) {
        this.tokenResumen = tokenResumen;
    }

    public LocalDateTime getFechaCita() {
        return fechaCita;
    }

    public void setFechaCita(LocalDateTime fechaCita) {
        this.fechaCita = fechaCita;
    }

    public String getObservacionesCita() {
        return observacionesCita;
    }

    public void setObservacionesCita(String observacionesCita) {
        this.observacionesCita = observacionesCita;
    }

    public LocalDateTime getFechaSenal() {
        return fechaSenal;
    }

    public void setFechaSenal(LocalDateTime fechaSenal) {
        this.fechaSenal = fechaSenal;
    }

    public boolean isCaducado(LocalDateTime ahora) {
        return fechaExpiracion != null && ahora.isAfter(fechaExpiracion);
    }

    public String getEmailHash() {
        return emailHash;
    }

    public void setEmailHash(String emailHash) {
        this.emailHash = emailHash;
    }
}

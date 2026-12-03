package es.prescripcionejercicio.entity;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/**
 * Registro de auditoría: quién hizo qué y cuándo (sin datos clínicos, solo identificadores). processInstanceId
 * enlaza los accesos a los datos de un paciente con su proceso (registro de accesos por paciente).
 */
@Entity
@Table(name = "evento_auditoria", indexes = {
        @Index(name = "idx_auditoria_fecha", columnList = "fecha"),
        @Index(name = "idx_auditoria_proceso", columnList = "process_instance_id")})
public class EventoAuditoria {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private LocalDateTime fecha;

    @Column(nullable = false, length = 50)
    private String usuario;

    @Column(nullable = false, length = 40)
    private String accion;

    @Column(length = 1000)
    private String detalle;

    @Column(length = 64)
    private String ip;

    /** Instancia del proceso a la que se refiere el evento (null si no es de ningún paciente). */
    @Column(name = "process_instance_id")
    private Long processInstanceId;

    public EventoAuditoria() {
    }

    public EventoAuditoria(String usuario, String accion, String detalle, String ip) {
        this(usuario, accion, detalle, ip, null);
    }

    public EventoAuditoria(String usuario, String accion, String detalle, String ip, Long processInstanceId) {
        this.fecha = LocalDateTime.now();
        this.usuario = usuario;
        this.accion = accion;
        this.detalle = detalle;
        this.ip = ip;
        this.processInstanceId = processInstanceId;
    }

    public Long getId() {
        return id;
    }

    public LocalDateTime getFecha() {
        return fecha;
    }

    public String getUsuario() {
        return usuario;
    }

    public String getAccion() {
        return accion;
    }

    public String getDetalle() {
        return detalle;
    }

    public String getIp() {
        return ip;
    }

    public Long getProcessInstanceId() {
        return processInstanceId;
    }
}

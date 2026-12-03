package es.prescripcionejercicio.entity;

import java.time.LocalDate;
import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/** Mejora 13: sesión de entrenamiento registrada por el paciente (una por día y proceso). */
@Entity
@Table(name = "sesion_entrenamiento",
        uniqueConstraints = @UniqueConstraint(name = "sesion_entrenamiento_dia_uk",
                columnNames = {"process_instance_id", "fecha"}),
        indexes = @Index(name = "idx_sesion_entrenamiento_proceso", columnList = "process_instance_id"))
public class SesionEntrenamiento {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "process_instance_id", nullable = false)
    private Long processInstanceId;

    /** Versión del entrenamiento publicada que tenía el paciente al registrarla. */
    @Column(nullable = false)
    private Integer version;

    @Column(nullable = false)
    private LocalDate fecha;

    /** Dolor durante la sesión (0-10). */
    @Column(nullable = false)
    private Integer dolor;

    /** Esfuerzo percibido (1-10). */
    @Column(nullable = false)
    private Integer esfuerzo;

    @Convert(converter = DatoCifrado.class)
    @Column(columnDefinition = "text")
    private String comentario;

    @Column(name = "fecha_registro", nullable = false)
    private LocalDateTime fechaRegistro;

    public SesionEntrenamiento() {
    }

    public SesionEntrenamiento(Long processInstanceId, int version, LocalDate fecha, int dolor, int esfuerzo,
                               String comentario, LocalDateTime fechaRegistro) {
        this.processInstanceId = processInstanceId;
        this.version = version;
        this.fecha = fecha;
        this.dolor = dolor;
        this.esfuerzo = esfuerzo;
        this.comentario = comentario;
        this.fechaRegistro = fechaRegistro;
    }

    public Long getId() {
        return id;
    }

    public Long getProcessInstanceId() {
        return processInstanceId;
    }

    public Integer getVersion() {
        return version;
    }

    public LocalDate getFecha() {
        return fecha;
    }

    public Integer getDolor() {
        return dolor;
    }

    public Integer getEsfuerzo() {
        return esfuerzo;
    }

    public String getComentario() {
        return comentario;
    }

    public LocalDateTime getFechaRegistro() {
        return fechaRegistro;
    }

    public void setFechaRegistro(LocalDateTime fechaRegistro) {
        this.fechaRegistro = fechaRegistro;
    }
}

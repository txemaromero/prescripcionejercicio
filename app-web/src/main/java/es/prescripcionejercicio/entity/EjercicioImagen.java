package es.prescripcionejercicio.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Mejora 12: imagen de un ejercicio del catálogo, aparte para no cargarla con el catálogo. */
@Entity
@Table(name = "ejercicio_imagen")
public class EjercicioImagen {

    @Id
    @Column(name = "ejercicio_id")
    private Long ejercicioId;

    /** bytea en PostgreSQL (y en H2, que lo admite en modo PostgreSQL): sin límite de tamaño ni objetos grandes. */
    @JdbcTypeCode(SqlTypes.VARBINARY)
    @Column(name = "contenido", nullable = false, columnDefinition = "bytea")
    private byte[] contenido;

    public EjercicioImagen() {
    }

    public EjercicioImagen(Long ejercicioId, byte[] contenido) {
        this.ejercicioId = ejercicioId;
        this.contenido = contenido;
    }

    public Long getEjercicioId() {
        return ejercicioId;
    }

    public byte[] getContenido() {
        return contenido;
    }

    public void setContenido(byte[] contenido) {
        this.contenido = contenido;
    }
}

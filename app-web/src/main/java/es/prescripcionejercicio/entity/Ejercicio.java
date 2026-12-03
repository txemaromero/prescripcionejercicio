package es.prescripcionejercicio.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** Ejercicio del catálogo. Solo los activos se ofrecen al diseñar un entrenamiento. */
@Entity
@Table(name = "ejercicio")
public class Ejercicio {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String nombre;

    @Column(length = 1000)
    private String descripcion;

    private String nivel;

    private String material;

    @Column(nullable = false)
    private boolean activo = true;

    @ManyToOne(optional = false)
    @JoinColumn(name = "tipo_ejercicio_id", nullable = false)
    private TipoEjercicio tipoEjercicio;

    /** Mejora 12: tipo MIME de la imagen (tabla ejercicio_imagen); null = sin imagen. */
    @Column(name = "imagen_tipo", length = 30)
    private String imagenTipo;

    /** Mejora 12: sube con cada imagen nueva (forma parte de su URL, para que no se use una copia antigua). */
    @Column(name = "imagen_version")
    private Integer imagenVersion;

    /** Mejora 12: enlace https a un vídeo que muestra cómo se hace el ejercicio. */
    @Column(name = "video_url", length = 500)
    private String videoUrl;

    public Ejercicio() {
    }

    public Ejercicio(String nombre, String descripcion, String nivel, String material, TipoEjercicio tipoEjercicio) {
        this.nombre = nombre;
        this.descripcion = descripcion;
        this.nivel = nivel;
        this.material = material;
        this.tipoEjercicio = tipoEjercicio;
        this.activo = true;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getNombre() {
        return nombre;
    }

    public void setNombre(String nombre) {
        this.nombre = nombre;
    }

    public String getDescripcion() {
        return descripcion;
    }

    public void setDescripcion(String descripcion) {
        this.descripcion = descripcion;
    }

    public String getNivel() {
        return nivel;
    }

    public void setNivel(String nivel) {
        this.nivel = nivel;
    }

    public String getMaterial() {
        return material;
    }

    public void setMaterial(String material) {
        this.material = material;
    }

    public boolean isActivo() {
        return activo;
    }

    public void setActivo(boolean activo) {
        this.activo = activo;
    }

    public TipoEjercicio getTipoEjercicio() {
        return tipoEjercicio;
    }

    public void setTipoEjercicio(TipoEjercicio tipoEjercicio) {
        this.tipoEjercicio = tipoEjercicio;
    }

    public String getImagenTipo() {
        return imagenTipo;
    }

    public void setImagenTipo(String imagenTipo) {
        this.imagenTipo = imagenTipo;
    }

    public int getImagenVersion() {
        return imagenVersion == null ? 0 : imagenVersion;
    }

    public void setImagenVersion(int imagenVersion) {
        this.imagenVersion = imagenVersion;
    }

    public String getVideoUrl() {
        return videoUrl;
    }

    public void setVideoUrl(String videoUrl) {
        this.videoUrl = videoUrl;
    }

    public boolean isTieneImagen() {
        return imagenTipo != null;
    }

    /** Ruta pública de la imagen (con su versión); null si no tiene. */
    public String getImagenRuta() {
        return imagenTipo == null ? null : "/catalogo/ejercicios/" + id + "/imagen?v=" + getImagenVersion();
    }
}

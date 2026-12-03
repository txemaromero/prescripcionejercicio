package es.prescripcionejercicio.model;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

import static es.prescripcionejercicio.model.TipoTarea.DISENO_ENTRENAMIENTO;
import static es.prescripcionejercicio.model.TipoTarea.EVALUACION_FISICA;
import static es.prescripcionejercicio.model.TipoTarea.EVALUACION_MEDICA;
import static es.prescripcionejercicio.model.TipoTarea.PRESCRIPCION_FISICA;
import static es.prescripcionejercicio.model.TipoTarea.REPROGRAMAR_CITA;
import static es.prescripcionejercicio.model.TipoTarea.SEGUIMIENTO_FISIO;
import static es.prescripcionejercicio.model.TipoTarea.SEGUIMIENTO_MEDICO;
import static es.prescripcionejercicio.model.TipoTarea.SUBIR_ENTRENAMIENTO;

/** Perfil profesional: prefijo de rutas, textos del área y tipos de tarea que le corresponden. */
public enum Perfil {

    MEDICO("medico", "Área del médico",
            "Evaluación médica inicial y seguimiento médico de los pacientes.",
            List.of(EVALUACION_MEDICA, SEGUIMIENTO_MEDICO)),
    FISIO1("fisio1", "Área de fisioterapia · evaluación",
            "Reprogramación de citas, evaluación física, prescripción y seguimiento fisioterapéutico.",
            List.of(REPROGRAMAR_CITA, EVALUACION_FISICA, PRESCRIPCION_FISICA, SEGUIMIENTO_FISIO)),
    FISIO2("fisio2", "Área de fisioterapia · entrenamiento",
            "Diseño de entrenamientos con el catálogo de ejercicios y publicación para el paciente.",
            List.of(DISENO_ENTRENAMIENTO, SUBIR_ENTRENAMIENTO)),
    ADMIN("admin", "Área de administración",
            "Acceso técnico a todas las áreas y tareas del prototipo.",
            List.of(EVALUACION_MEDICA, SEGUIMIENTO_MEDICO, REPROGRAMAR_CITA, EVALUACION_FISICA,
                    PRESCRIPCION_FISICA, SEGUIMIENTO_FISIO, DISENO_ENTRENAMIENTO, SUBIR_ENTRENAMIENTO));

    private final String ruta;
    private final String titulo;
    private final String descripcion;
    private final List<TipoTarea> tareas;

    Perfil(String ruta, String titulo, String descripcion, List<TipoTarea> tareas) {
        this.ruta = ruta;
        this.titulo = titulo;
        this.descripcion = descripcion;
        this.tareas = tareas;
    }

    /** Perfil del usuario autenticado según su rol (ADMIN tiene prioridad). */
    public static Optional<Perfil> desde(Authentication authentication) {
        if (authentication == null) {
            return Optional.empty();
        }
        List<String> roles = authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
        if (roles.contains("ROLE_ADMIN")) {
            return Optional.of(ADMIN);
        }
        return Arrays.stream(values()).filter(p -> roles.contains("ROLE_" + p.name())).findFirst();
    }

    public static Optional<Perfil> porRuta(String ruta) {
        return Arrays.stream(values()).filter(p -> p.ruta.equals(ruta)).findFirst();
    }

    public boolean puedeVer(TipoTarea tipo) {
        return tareas.contains(tipo);
    }

    public String getRuta() {
        return ruta;
    }

    public String getTitulo() {
        return titulo;
    }

    public String getDescripcion() {
        return descripcion;
    }

    public List<TipoTarea> getTareas() {
        return tareas;
    }
}

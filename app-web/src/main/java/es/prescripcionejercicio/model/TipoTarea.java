package es.prescripcionejercicio.model;

import java.util.Arrays;
import java.util.Optional;

/**
 * Tareas de usuario del BPMN. El TaskName técnico (sin tildes) es estable y se usa para enrutar;
 * KIE Server expone como nombre de la tarea el nombre visible del nodo, por eso se aceptan ambos.
 */
public enum TipoTarea {

    EVALUACION_MEDICA("EvaluacionMedica", "Evaluación médica", "evaluacion", "evaluacion-medica",
            "Abrir evaluación médica", "Evaluaciones médicas pendientes", "No hay evaluaciones médicas pendientes."),
    EVALUACION_FISICA("EvaluacionFisica", "Evaluación física", "evaluacion_fisica", "evaluacion-fisica",
            "Abrir evaluación física", "Evaluaciones físicas pendientes", "No hay evaluaciones físicas pendientes."),
    PRESCRIPCION_FISICA("PrescripcionFisica", "Prescripción física", "prescripcion_fisica", "prescripcion",
            "Abrir prescripción física", "Prescripciones físicas pendientes", "No hay prescripciones físicas pendientes."),
    DISENO_ENTRENAMIENTO("DisenoEntrenamiento", "Diseño de entrenamiento", "entrenamiento", "entrenamiento",
            "Abrir diseño de entrenamiento", "Diseños de entrenamiento pendientes",
            "No hay diseños de entrenamiento pendientes."),
    SUBIR_ENTRENAMIENTO("SubirEntrenamiento", "Subir entrenamiento", "subir_entrenamiento", "subir-entrenamiento",
            "Abrir publicación", "Entrenamientos pendientes de publicación",
            "No hay entrenamientos pendientes de publicación."),
    SEGUIMIENTO_FISIO("SeguimientoFisio", "Seguimiento fisioterapéutico", "seguimiento_fisio", "seguimiento-fisio",
            "Abrir seguimiento", "Seguimientos pendientes", "No hay seguimientos pendientes."),
    SEGUIMIENTO_MEDICO("SeguimientoMedico", "Seguimiento médico", "seguimiento_medico", "seguimiento-medico",
            "Abrir seguimiento médico", "Seguimientos médicos pendientes", "No hay seguimientos médicos pendientes."),
    /** Subproceso de reprogramación (mejora 13.4): el paciente ha pedido otra fecha para la cita. */
    REPROGRAMAR_CITA("ReprogramarCita", "Reprogramar cita", "reprogramar_cita", "reprogramar-cita",
            "Proponer nueva fecha", "Citas pendientes de reprogramar", "No hay citas pendientes de reprogramar.");

    private final String taskName;
    private final String nombreVisible;
    private final String plantilla;
    private final String accion;
    private final String textoBoton;
    private final String categoria;
    private final String mensajeVacio;

    TipoTarea(String taskName, String nombreVisible, String plantilla, String accion, String textoBoton,
              String categoria, String mensajeVacio) {
        this.taskName = taskName;
        this.nombreVisible = nombreVisible;
        this.plantilla = plantilla;
        this.accion = accion;
        this.textoBoton = textoBoton;
        this.categoria = categoria;
        this.mensajeVacio = mensajeVacio;
    }

    /** Resuelve el tipo a partir del TaskName técnico o del nombre visible (el primero que coincida). */
    public static Optional<TipoTarea> desde(String... nombres) {
        for (String nombre : nombres) {
            if (nombre == null) {
                continue;
            }
            Optional<TipoTarea> tipo = Arrays.stream(values())
                    .filter(t -> t.taskName.equals(nombre) || t.nombreVisible.equals(nombre))
                    .findFirst();
            if (tipo.isPresent()) {
                return tipo;
            }
        }
        return Optional.empty();
    }

    public String getTaskName() {
        return taskName;
    }

    public String getNombreVisible() {
        return nombreVisible;
    }

    /** Plantilla Thymeleaf del formulario. */
    public String getPlantilla() {
        return plantilla;
    }

    /** Último segmento de la ruta POST que completa la tarea. */
    public String getAccion() {
        return accion;
    }

    public String getTextoBoton() {
        return textoBoton;
    }

    public String getCategoria() {
        return categoria;
    }

    public String getMensajeVacio() {
        return mensajeVacio;
    }
}

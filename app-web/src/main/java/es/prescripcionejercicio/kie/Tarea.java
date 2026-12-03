package es.prescripcionejercicio.kie;

import java.util.List;

/** Tarea de KIE Server con sus asignaciones; taskName es el nombre técnico estable (TaskName del BPMN). */
public record Tarea(Long id, String nombre, String taskName, String estado, Long processInstanceId,
                    String propietario, List<String> propietariosPotenciales) {

    public Tarea {
        propietariosPotenciales = propietariosPotenciales == null ? List.of() : List.copyOf(propietariosPotenciales);
    }
}

package es.prescripcionejercicio.kie;

import java.time.LocalDateTime;

/** Tarea de un listado de KIE Server (nombre visible, estado Ready/Reserved/InProgress/Completed...). */
public record ResumenTarea(Long id, String nombre, String estado, Long processInstanceId, LocalDateTime creada,
                           String propietario) {
}

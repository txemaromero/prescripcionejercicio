package es.prescripcionejercicio.model;

import java.time.LocalDateTime;

/** Resumen publicado de un paciente tal como lo devuelve resumen-api para sus derechos (sin el token del enlace). */
public record ResumenTitular(
        Long id,
        Long processInstanceId,
        Integer version,
        String nombrePaciente,
        String apellidosPaciente,
        String emailPaciente,
        String nombrePlan,
        Integer duracionSemanas,
        Integer frecuenciaSemanal,
        String indicacionesGenerales,
        String observacionesEntrenador,
        String ejerciciosSeleccionados,
        LocalDateTime fechaCreacion,
        LocalDateTime fechaExpiracion,
        LocalDateTime fechaRevocacion) {
}

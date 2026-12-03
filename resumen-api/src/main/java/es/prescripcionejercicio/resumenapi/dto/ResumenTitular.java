package es.prescripcionejercicio.resumenapi.dto;

import java.time.LocalDateTime;

import es.prescripcionejercicio.resumenapi.entity.ResumenEntrenamiento;

/** Datos de un resumen para el derecho de acceso del paciente (sin el token del enlace, que es una credencial). */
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

    public static ResumenTitular desde(ResumenEntrenamiento r) {
        return new ResumenTitular(r.getId(), r.getProcessInstanceId(), r.getVersion(), r.getNombrePaciente(),
                r.getApellidosPaciente(), r.getEmailPaciente(), r.getNombrePlan(), r.getDuracionSemanas(),
                r.getFrecuenciaSemanal(), r.getIndicacionesGenerales(), r.getObservacionesEntrenador(),
                r.getEjerciciosSeleccionados(), r.getFechaCreacion(), r.getFechaExpiracion(), r.getFechaRevocacion());
    }
}

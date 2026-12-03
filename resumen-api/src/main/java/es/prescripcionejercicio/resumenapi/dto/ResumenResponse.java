package es.prescripcionejercicio.resumenapi.dto;

import java.time.LocalDateTime;

import es.prescripcionejercicio.resumenapi.entity.ResumenEntrenamiento;

/**
 * Resumen devuelto en JSON (formato de la API) más el versionado: versión de
 * este resumen, última versión disponible de la misma instancia y, si es más reciente, su token.
 */
public record ResumenResponse(
        Long id,
        Long processInstanceId,
        String nombrePaciente,
        String apellidosPaciente,
        String emailPaciente,
        String nombrePlan,
        Integer duracionSemanas,
        Integer frecuenciaSemanal,
        String indicacionesGenerales,
        String observacionesEntrenador,
        String ejerciciosSeleccionados,
        String tokenAcceso,
        LocalDateTime fechaCreacion,
        Integer version,
        Integer ultimaVersion,
        String tokenUltimaVersion) {

    /** Resumen que es a la vez la última versión (p. ej., recién creado). */
    public static ResumenResponse desde(ResumenEntrenamiento r) {
        return desde(r, null);
    }

    /** Resumen con la referencia a una versión posterior disponible (null si no la hay). */
    public static ResumenResponse desde(ResumenEntrenamiento r, ResumenEntrenamiento posterior) {
        return new ResumenResponse(r.getId(), r.getProcessInstanceId(), r.getNombrePaciente(),
                r.getApellidosPaciente(), r.getEmailPaciente(), r.getNombrePlan(), r.getDuracionSemanas(),
                r.getFrecuenciaSemanal(), r.getIndicacionesGenerales(), r.getObservacionesEntrenador(),
                r.getEjerciciosSeleccionados(), r.getTokenAcceso(), r.getFechaCreacion(), r.getVersion(),
                posterior != null ? posterior.getVersion() : r.getVersion(),
                posterior != null ? posterior.getTokenAcceso() : null);
    }
}

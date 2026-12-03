package es.prescripcionejercicio.model;

/** Petición enviada a resumen-api (POST /api/resumenes) al publicar un entrenamiento. */
public record CrearResumenRequest(
        Long processInstanceId,
        String nombrePaciente,
        String apellidosPaciente,
        String emailPaciente,
        String nombrePlan,
        Integer duracionSemanas,
        Integer frecuenciaSemanal,
        String indicacionesGenerales,
        String observacionesEntrenador,
        String ejerciciosSeleccionados) {
}

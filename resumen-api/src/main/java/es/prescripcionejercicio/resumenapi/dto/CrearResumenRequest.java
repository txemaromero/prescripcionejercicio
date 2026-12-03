package es.prescripcionejercicio.resumenapi.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Datos enviados por app-web al publicar un entrenamiento (los textos cortos van a columnas de 255). */
public record CrearResumenRequest(
        @NotNull Long processInstanceId,
        @NotBlank @Size(max = 255) String nombrePaciente,
        @NotBlank @Size(max = 255) String apellidosPaciente,
        @Email @Size(max = 255) String emailPaciente,
        @NotBlank @Size(max = 255) String nombrePlan,
        @NotNull @Min(1) Integer duracionSemanas,
        @NotNull @Min(1) @Max(7) Integer frecuenciaSemanal,
        String indicacionesGenerales,
        String observacionesEntrenador,
        @NotBlank String ejerciciosSeleccionados) {
}

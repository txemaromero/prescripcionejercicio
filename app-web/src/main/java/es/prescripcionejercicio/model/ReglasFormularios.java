package es.prescripcionejercicio.model;

import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Comprobaciones en servidor de los datos que después exige resumen-api (mismas anotaciones). Sin ellas,
 * un valor que el HTML acepta (p. ej., un nombre solo con espacios) bloquearía la publicación del
 * entrenamiento cuando ya no se puede corregir la etapa que lo introdujo.
 */
public final class ReglasFormularios {

    private ReglasFormularios() {
    }

    public record ContactoPaciente(
            @NotBlank(message = "El nombre del paciente es obligatorio.")
            @Size(max = 255, message = "El nombre del paciente no puede superar 255 caracteres.")
            String nombre,
            @NotBlank(message = "Los apellidos del paciente son obligatorios.")
            @Size(max = 255, message = "Los apellidos del paciente no pueden superar 255 caracteres.")
            String apellidos,
            @NotBlank(message = "El email del paciente es obligatorio.")
            @Email(message = "El email del paciente no es válido.")
            @Size(max = 255, message = "El email del paciente no puede superar 255 caracteres.")
            String email) {
    }

    public record CriteriosPrescripcion(
            @NotNull(message = "Indica la duración en semanas.")
            @Min(value = 1, message = "La duración debe ser de al menos 1 semana.")
            Integer duracionSemanas,
            @NotNull(message = "Indica la frecuencia semanal.")
            @Min(value = 1, message = "La frecuencia semanal debe estar entre 1 y 7 días.")
            @Max(value = 7, message = "La frecuencia semanal debe estar entre 1 y 7 días.")
            Integer frecuenciaSemanal) {
    }

    /** Nueva propuesta de cita: fecha futura (null si falta o no tiene el formato del campo datetime-local). */
    public record DatosReprogramacion(
            @NotNull(message = "Indica la fecha y la hora de la nueva cita.")
            @Future(message = "La nueva cita debe ser posterior al momento actual.")
            LocalDateTime fechaCita,
            @Size(max = 500, message = "Las observaciones no pueden superar 500 caracteres.")
            String observaciones) {
    }

    /** Mejora 11: fecha opcional de la cita con fisioterapia indicada en la evaluación médica. */
    public record FechaCitaInicial(
            @Future(message = "La cita con fisioterapia debe ser posterior al momento actual.")
            LocalDateTime fechaCita) {
    }

    /** Mejora 10: cierre del caso en lugar de una nueva propuesta. */
    public record DatosCierreCaso(
            @NotBlank(message = "Indica el motivo del cierre del caso.")
            @Size(max = 500, message = "El motivo no puede superar 500 caracteres.")
            String motivoCierre) {
    }

    /** Interpreta el valor del campo datetime-local (aaaa-MM-ddTHH:mm); null si está vacío o mal formado. */
    public static LocalDateTime fechaHora(String valor) {
        if (valor == null || valor.isBlank()) {
            return null;
        }
        try {
            return LocalDateTime.parse(valor.strip()).truncatedTo(ChronoUnit.MINUTES);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** Alta o modificación de un ejercicio del catálogo (administración). */
    public record DatosEjercicio(
            @NotBlank(message = "El nombre del ejercicio es obligatorio.")
            @Size(max = 255, message = "El nombre del ejercicio no puede superar 255 caracteres.")
            String nombre,
            @Size(max = 1000, message = "La descripción no puede superar 1000 caracteres.")
            String descripcion,
            @Size(max = 255, message = "El nivel no puede superar 255 caracteres.")
            String nivel,
            @Size(max = 255, message = "El material no puede superar 255 caracteres.")
            String material,
            @NotNull(message = "Selecciona el tipo de ejercicio.")
            Long tipoId,
            boolean activo) {
    }

    /** Alta o modificación de un tipo de ejercicio (administración). */
    public record DatosTipoEjercicio(
            @NotBlank(message = "El nombre del tipo es obligatorio.")
            @Size(max = 255, message = "El nombre del tipo no puede superar 255 caracteres.")
            String nombre,
            @Size(max = 1000, message = "La descripción no puede superar 1000 caracteres.")
            String descripcion) {
    }

    public record DatosPlan(
            @NotBlank(message = "El nombre del plan es obligatorio.")
            @Size(max = 255, message = "El nombre del plan no puede superar 255 caracteres.")
            String nombrePlan) {
    }
}

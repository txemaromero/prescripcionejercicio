package es.prescripcionejercicio.resumenapi.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Petición de los derechos del paciente (acceso, supresión): el email va en el cuerpo, nunca en la URL. */
public record SolicitudTitular(@NotBlank @Email @Size(max = 255) String email) {
}

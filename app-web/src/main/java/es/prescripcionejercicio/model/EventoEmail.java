package es.prescripcionejercicio.model;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Evento publicado en el tópico "emails":
 * {"nombre":"…","apellidos":"…","email":"…","emailEnvioId":28,"tokenRespuesta":"…"}
 * Mejora 9: un recordatorio de cita añade "recordatorio":true (reenvía la misma invitación); en el resto de eventos
 * el campo no aparece, así que el formato no cambia.
 */
public record EventoEmail(
        String nombre,
        String apellidos,
        String email,
        Long emailEnvioId,
        String tokenRespuesta,
        @JsonInclude(JsonInclude.Include.NON_NULL) Boolean recordatorio) {

    public EventoEmail(String nombre, String apellidos, String email, Long emailEnvioId, String tokenRespuesta) {
        this(nombre, apellidos, email, emailEnvioId, tokenRespuesta, null);
    }

    public boolean esRecordatorio() {
        return Boolean.TRUE.equals(recordatorio);
    }
}

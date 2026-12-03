package es.prescripcionejercicio.entity;

/** Respuesta del paciente a la cita propuesta. */
public enum EstadoRespuesta {
    PENDIENTE_RESPUESTA,
    CONFIRMADO,
    SOLICITA_NUEVA_CITA,
    /** Mejora 10: el paciente canceló la cita desde el enlace del correo. */
    CANCELADA,
    /** Mejora 10: el paciente confirmó, pero fisio1 registró que no acudió. */
    NO_ACUDIO;

    /** Respuestas que abren la tarea «Reprogramar cita» (señal SolicitudNuevaCita). */
    public boolean abreReprogramacion() {
        return this == SOLICITA_NUEVA_CITA || this == CANCELADA || this == NO_ACUDIO;
    }

    /** Texto para el profesional. */
    public String getMotivo() {
        return switch (this) {
            case PENDIENTE_RESPUESTA -> "Sin respuesta";
            case CONFIRMADO -> "Cita confirmada";
            case SOLICITA_NUEVA_CITA -> "El paciente pide otra fecha";
            case CANCELADA -> "El paciente ha cancelado la cita";
            case NO_ACUDIO -> "El paciente no acudió a la cita";
        };
    }
}

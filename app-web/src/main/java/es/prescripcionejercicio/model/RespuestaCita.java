package es.prescripcionejercicio.model;

import es.prescripcionejercicio.entity.EmailEnvio;

/** Resultado de usar un enlace de respuesta a la cita. */
public record RespuestaCita(Resultado resultado, EmailEnvio envio) {

    public enum Resultado {
        /** Respuesta registrada (o repetición idéntica de una ya registrada). */
        REGISTRADA,
        NO_EXISTE,
        CADUCADA,
        /** Sustituido por una propuesta de cita más reciente. */
        REVOCADA,
        /** El paciente ya respondió otra cosa con este enlace (uso único). */
        YA_RESPONDIDA
    }

    public static RespuestaCita de(Resultado resultado) {
        return new RespuestaCita(resultado, null);
    }
}

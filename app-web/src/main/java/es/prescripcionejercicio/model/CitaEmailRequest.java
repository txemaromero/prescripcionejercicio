package es.prescripcionejercicio.model;

import java.time.LocalDateTime;

import es.prescripcionejercicio.entity.EmailEnvio;

/**
 * Datos necesarios para redactar y enviar el correo de cita. La fecha y las observaciones se leen del registro de la
 * notificación (el evento Kafka no cambia). secuencia numera las propuestas de la instancia (0 = invitación inicial):
 * distingue las reprogramadas y, en el archivo de calendario, hace que una propuesta nueva sustituya a la anterior.
 */
public record CitaEmailRequest(
        Long emailEnvioId,
        Long processInstanceId,
        String nombre,
        String apellidos,
        String email,
        String tokenRespuesta,
        LocalDateTime fechaCita,
        String observaciones,
        int secuencia) {

    public static CitaEmailRequest desde(EventoEmail evento, EmailEnvio envio, int secuencia) {
        return new CitaEmailRequest(evento.emailEnvioId(), envio.getProcessInstanceId(), evento.nombre(),
                evento.apellidos(), evento.email(), evento.tokenRespuesta(), envio.getFechaCita(),
                envio.getObservacionesCita(), secuencia);
    }

    /** Sin evento (descarga del archivo de calendario desde la página de respuesta). */
    public static CitaEmailRequest desde(EmailEnvio envio, int secuencia) {
        return new CitaEmailRequest(envio.getId(), envio.getProcessInstanceId(), envio.getNombrePaciente(),
                envio.getApellidosPaciente(), envio.getEmailDestino(), envio.getTokenRespuesta(), envio.getFechaCita(),
                envio.getObservacionesCita(), secuencia);
    }

    /** Nueva propuesta tras una reprogramación (no la invitación inicial). */
    public boolean isReprogramada() {
        return secuencia > 0;
    }
}

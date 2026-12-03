package es.prescripcionejercicio.service;

import java.time.format.DateTimeFormatter;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import es.prescripcionejercicio.model.CitaEmailRequest;
import es.prescripcionejercicio.model.EventoEmail;

/**
 * Redacta y envía por SMTP los correos al paciente: la cita (inicial o reprogramada) con los enlaces de
 * respuesta y el enlace al resumen del entrenamiento publicado. Mejora 11: si la cita tiene fecha, el correo lleva
 * además el archivo de calendario (cita.ics).
 */
@Service
public class EmailService {

    static final String ASUNTO = "Cita de revisión con fisioterapia";
    static final String ASUNTO_REPROGRAMADA = "Nueva propuesta de cita de revisión con fisioterapia";
    static final String ASUNTO_RESUMEN = "Tu plan de entrenamiento está disponible";
    static final String ASUNTO_RECORDATORIO = "Recordatorio: responde a tu cita de revisión con fisioterapia";
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");

    private final JavaMailSender mailSender;
    private final CalendarioCitas calendario;
    private final String remitente;
    private final String baseUrl;

    public EmailService(JavaMailSender mailSender, CalendarioCitas calendario,
                        @Value("${app.mail.from:}") String remitente,
                        @Value("${spring.mail.username:}") String usuarioSmtp,
                        @Value("${app.base-url:http://localhost:9090}") String baseUrl) {
        this.mailSender = mailSender;
        this.calendario = calendario;
        this.remitente = remitente.isBlank() ? usuarioSmtp : remitente;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    public void enviarCita(CitaEmailRequest cita) {
        enviarInvitacion(cita, cita.isReprogramada() ? ASUNTO_REPROGRAMADA : ASUNTO, texto(cita));
    }

    /** Mejora 9: la misma invitación, con sus mismos enlaces, precedida de un recordatorio. */
    public void enviarRecordatorio(CitaEmailRequest cita) {
        enviarInvitacion(cita, ASUNTO_RECORDATORIO,
                "Te recordamos que aún no has respondido a la propuesta de cita.\n\n" + texto(cita));
    }

    /** Texto plano o, si la cita tiene fecha, texto más el archivo de calendario adjunto. */
    private void enviarInvitacion(CitaEmailRequest cita, String asunto, String texto) {
        if (cita.fechaCita() == null) {
            SimpleMailMessage mensaje = new SimpleMailMessage();
            if (!remitente.isBlank()) {
                mensaje.setFrom(remitente);
            }
            mensaje.setTo(cita.email());
            mensaje.setSubject(asunto);
            mensaje.setText(texto);
            mailSender.send(mensaje);
            return;
        }
        MimeMessage mensaje = mailSender.createMimeMessage();
        try {
            MimeMessageHelper ayudante = new MimeMessageHelper(mensaje, true, "UTF-8");
            if (!remitente.isBlank()) {
                ayudante.setFrom(remitente);
            }
            ayudante.setTo(cita.email());
            ayudante.setSubject(asunto);
            ayudante.setText(texto);
            ayudante.addAttachment(CalendarioCitas.NOMBRE, new ByteArrayResource(calendario.generar(cita)),
                    CalendarioCitas.TIPO);
        } catch (MessagingException e) {
            throw new MailPreparationException("No se pudo preparar el correo de la cita", e);
        }
        mailSender.send(mensaje);
    }

    /** Mejora 9: aviso al administrador (tareas vencidas). */
    public void enviarAviso(String destinatario, String asunto, String texto) {
        SimpleMailMessage mensaje = new SimpleMailMessage();
        if (!remitente.isBlank()) {
            mensaje.setFrom(remitente);
        }
        mensaje.setTo(destinatario);
        mensaje.setSubject(asunto);
        mensaje.setText(texto);
        mailSender.send(mensaje);
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void enviarResumen(EventoEmail destinatario, String tokenResumen) {
        SimpleMailMessage mensaje = new SimpleMailMessage();
        if (!remitente.isBlank()) {
            mensaje.setFrom(remitente);
        }
        mensaje.setTo(destinatario.email());
        mensaje.setSubject(ASUNTO_RESUMEN);
        mensaje.setText(textoResumen(destinatario, tokenResumen));
        mailSender.send(mensaje);
    }

    String textoResumen(EventoEmail destinatario, String tokenResumen) {
        return "Hola " + destinatario.nombre() + " " + destinatario.apellidos() + ",\n"
                + "Tu fisioterapeuta ha publicado tu plan de entrenamiento personalizado. "
                + "Puedes consultarlo e imprimirlo en este enlace:\n"
                + baseUrl + "/entrenamiento/resumen/" + tokenResumen + "\n";
    }

    String texto(CitaEmailRequest cita) {
        String cuando = cita.fechaCita() == null ? ""
                : " el " + cita.fechaCita().format(FECHA) + " a las " + cita.fechaCita().format(HORA);
        String observaciones = cita.observaciones() != null && !cita.observaciones().isBlank()
                ? "Observaciones del centro: " + cita.observaciones().strip() + "\n" : "";
        String presentacion;
        if (cita.isReprogramada()) {
            presentacion = "Atendiendo a tu solicitud, te proponemos una nueva cita para revisión con fisioterapia"
                    + cuando + ".\n" + observaciones + "Los enlaces de correos anteriores ya no son válidos. ";
        } else {
            presentacion = "Has sido asignado una cita para revisión con fisioterapia" + cuando + ". " + observaciones;
        }
        return "Hola " + cita.nombre() + " " + cita.apellidos() + ",\n"
                + presentacion
                + (cita.fechaCita() != null ? "Puedes añadirla a tu calendario con el archivo adjunto (cita.ics).\n" : "")
                + "Puedes responder usando uno de estos enlaces:\n"
                + "Confirmar cita: " + baseUrl + "/respuesta/confirmar?token=" + cita.tokenRespuesta() + "\n"
                + "Solicitar nueva cita: " + baseUrl + "/respuesta/nueva-cita?token=" + cita.tokenRespuesta() + "\n"
                + "No podré acudir (cancelar la cita): " + baseUrl + "/respuesta/cancelar?token="
                + cita.tokenRespuesta() + "\n";
    }
}

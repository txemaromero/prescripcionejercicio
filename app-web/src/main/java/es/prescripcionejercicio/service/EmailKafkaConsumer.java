package es.prescripcionejercicio.service;

import java.time.LocalDateTime;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;

import es.prescripcionejercicio.config.KafkaConfig;
import es.prescripcionejercicio.entity.EmailEnvio;
import es.prescripcionejercicio.entity.EstadoEnvio;
import es.prescripcionejercicio.entity.EstadoRespuesta;
import es.prescripcionejercicio.entity.TipoNotificacion;
import es.prescripcionejercicio.model.CitaEmailRequest;
import es.prescripcionejercicio.model.EventoEmail;

/**
 * Consume los eventos del tópico "emails" y envía por SMTP el correo de cita o el del resumen publicado
 * (según el tipo del registro; el evento es el mismo).
 * Idempotente: un evento repetido de una notificación ya enviada (o revocada) se ignora. Si el envío
 * falla, la excepción se relanza para que el DefaultErrorHandler reintente y, al agotar los
 * reintentos, mande el evento a emails.DLT (RecuperadorNotificaciones).
 */
@Service
public class EmailKafkaConsumer {

    private static final Logger log = LoggerFactory.getLogger(EmailKafkaConsumer.class);

    private final EmailService emailService;
    private final EmailEnvioService emailEnvioService;

    public EmailKafkaConsumer(EmailService emailService, EmailEnvioService emailEnvioService) {
        this.emailService = emailService;
        this.emailEnvioService = emailEnvioService;
    }

    @KafkaListener(topics = KafkaConfig.TOPICO_EMAILS, autoStartup = "${app.kafka.listener.auto-startup:true}")
    public void consumir(EventoEmail evento) {
        Optional<EmailEnvio> envio = emailEnvioService.buscar(evento.emailEnvioId());
        if (envio.isEmpty()) {
            log.warn("Evento de la notificación {} sin registro asociado: se descarta", evento.emailEnvioId());
            return;
        }
        if (evento.esRecordatorio()) {
            recordar(evento, envio.get());
            return;
        }
        if (envio.get().getEstadoEnvio() == EstadoEnvio.ENVIADO) {
            log.info("Notificación {} ya enviada: evento duplicado ignorado", evento.emailEnvioId());
            return;
        }
        if (envio.get().isRevocado()) {
            log.info("Notificación {} revocada: no se envía", evento.emailEnvioId());
            return;
        }
        try {
            if (envio.get().getTipo() == TipoNotificacion.RESUMEN) {
                emailService.enviarResumen(evento, envio.get().getTokenResumen());
            } else {
                emailService.enviarCita(CitaEmailRequest.desde(evento, envio.get(),
                        emailEnvioService.secuenciaCita(envio.get())));
            }
        } catch (RuntimeException e) {
            emailEnvioService.registrarIntentoFallido(evento.emailEnvioId(), "Error al enviar el correo: " + e.getMessage());
            throw e;
        }
        emailEnvioService.marcarEnviado(evento.emailEnvioId());
        log.info("Email enviado correctamente mediante Kafka (notificación {} de tipo {})", evento.emailEnvioId(),
                envio.get().getTipo());
    }

    /**
     * Mejora 9: reenvío de la invitación como recordatorio. Solo si sigue sin respuesta y con los enlaces vigentes
     * (el paciente pudo responder entre la publicación y el consumo). Un fallo se reintenta igual que un envío, pero
     * al agotar los reintentos no marca en ERROR la invitación, que ya se entregó.
     */
    private void recordar(EventoEmail evento, EmailEnvio envio) {
        if (envio.getEstadoRespuesta() != EstadoRespuesta.PENDIENTE_RESPUESTA || envio.isRevocado()
                || envio.isCaducado(LocalDateTime.now())) {
            log.info("Notificación {} ya respondida o sin enlaces vigentes: recordatorio descartado",
                    evento.emailEnvioId());
            return;
        }
        emailService.enviarRecordatorio(
                CitaEmailRequest.desde(evento, envio, emailEnvioService.secuenciaCita(envio)));
        emailEnvioService.registrarRecordatorio(evento.emailEnvioId());
        log.info("Recordatorio de cita enviado (notificación {})", evento.emailEnvioId());
    }
}

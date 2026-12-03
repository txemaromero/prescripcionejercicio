package es.prescripcionejercicio.service;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;

import es.prescripcionejercicio.model.EventoEmail;

/**
 * Se ejecuta cuando un evento agota los reintentos o no se puede deserializar: marca la notificación en
 * ERROR (si se conoce) y publica el registro original en el Dead Letter Topic (emails.DLT).
 */
public class RecuperadorNotificaciones implements ConsumerRecordRecoverer {

    private static final Logger log = LoggerFactory.getLogger(RecuperadorNotificaciones.class);

    private final EmailEnvioService emailEnvioService;
    private final DeadLetterPublishingRecoverer dlt;

    public RecuperadorNotificaciones(EmailEnvioService emailEnvioService, DeadLetterPublishingRecoverer dlt) {
        this.emailEnvioService = emailEnvioService;
        this.dlt = dlt;
    }

    @Override
    public void accept(ConsumerRecord<?, ?> registro, Exception excepcion) {
        marcarAgotado(registro.value(), excepcion);
        dlt.accept(registro, excepcion);
    }

    void marcarAgotado(Object valor, Exception excepcion) {
        Throwable causa = excepcion.getCause() != null ? excepcion.getCause() : excepcion;
        if (valor instanceof EventoEmail evento && evento.esRecordatorio()) {
            log.error("Recordatorio de la notificación {} no entregado, enviado a emails.DLT: {}", evento.emailEnvioId(),
                    causa.getMessage());
        } else if (valor instanceof EventoEmail evento) {
            emailEnvioService.marcarError(evento.emailEnvioId(),
                    "Reintentos agotados, enviado a emails.DLT: " + causa.getMessage());
        } else {
            log.error("Evento no procesable enviado a emails.DLT: {}", causa.getMessage());
        }
    }
}

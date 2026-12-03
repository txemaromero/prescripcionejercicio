package es.prescripcionejercicio.service;

import java.util.concurrent.CompletableFuture;

import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Service;

import es.prescripcionejercicio.config.KafkaConfig;
import es.prescripcionejercicio.model.EventoEmail;

/** Publica los eventos de notificación en el tópico "emails" (JSON). */
@Service
public class EmailKafkaProducer {

    private final KafkaTemplate<String, EventoEmail> kafkaTemplate;

    public EmailKafkaProducer(KafkaTemplate<String, EventoEmail> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    public CompletableFuture<SendResult<String, EventoEmail>> publicar(EventoEmail evento) {
        return kafkaTemplate.send(KafkaConfig.TOPICO_EMAILS, String.valueOf(evento.emailEnvioId()), evento);
    }
}

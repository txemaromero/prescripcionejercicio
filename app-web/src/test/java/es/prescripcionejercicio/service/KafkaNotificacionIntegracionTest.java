package es.prescripcionejercicio.service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import es.prescripcionejercicio.DatosPrueba;
import es.prescripcionejercicio.config.KafkaConfig;
import es.prescripcionejercicio.entity.EmailEnvio;
import es.prescripcionejercicio.entity.EstadoEnvio;
import es.prescripcionejercicio.repository.EmailEnvioRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

/**
 * Recorrido real por un broker Kafka embebido (KRaft): envío correcto, reintentos tras fallos del SMTP y
 * publicación en emails.DLT al agotarlos.
 */
@SpringBootTest
@ActiveProfiles("test")
@EmbeddedKafka(partitions = 1, topics = {KafkaConfig.TOPICO_EMAILS, KafkaConfig.TOPICO_EMAILS_DLT,
        KafkaConfig.TOPICO_RECORDATORIO_CITA, KafkaConfig.TOPICO_TAREA_VENCIDA})
@TestPropertySource(properties = {
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "app.kafka.listener.auto-startup=true",
        "app.kafka.reintentos.max=2",
        "app.kafka.reintentos.intervalo-ms=100"
})
class KafkaNotificacionIntegracionTest {

    @Autowired
    private EmailEnvioService emailEnvioService;

    @Autowired
    private EmailEnvioRepository emailEnvioRepository;

    @Autowired
    private EmbeddedKafkaBroker broker;

    @MockitoBean
    private JavaMailSender javaMailSender;

    @Autowired
    private JdbcTemplate jdbc;

    /** Asuntos de los correos enviados (los que el SMTP simulado acepta). */
    private final List<String> asuntos = new CopyOnWriteArrayList<>();

    /** Fallos que quedan por simular por notificación (el resto de envíos funcionan). */
    private final Map<String, AtomicInteger> fallosPendientes = new java.util.concurrent.ConcurrentHashMap<>();

    private void simularSmtp() {
        doAnswer(invocacion -> {
            SimpleMailMessage mensaje = invocacion.getArgument(0);
            AtomicInteger fallos = fallosPendientes.get(mensaje.getTo()[0]);
            if (fallos != null && fallos.getAndDecrement() > 0) {
                throw new MailSendException("SMTP no disponible");
            }
            asuntos.add(mensaje.getSubject() + " -> " + mensaje.getTo()[0]);
            return null;
        }).when(javaMailSender).send(any(SimpleMailMessage.class));
    }

    private EmailEnvio notificar(long processInstanceId, String email, int fallos) {
        fallosPendientes.put(email, new AtomicInteger(fallos));
        simularSmtp();
        es.prescripcionejercicio.EvaluacionMedica evaluacion = DatosPrueba.evaluacionMedica(true);
        evaluacion.setEmail(email);
        return emailEnvioService.registrarYPublicar(processInstanceId, evaluacion);
    }

    private EmailEnvio esperarEstado(EmailEnvio envio, EstadoEnvio esperado) throws InterruptedException {
        Instant limite = Instant.now().plus(Duration.ofSeconds(40));
        EmailEnvio actual = envio;
        while (Instant.now().isBefore(limite)) {
            actual = emailEnvioRepository.findById(envio.getId()).orElseThrow();
            if (actual.getEstadoEnvio() == esperado) {
                return actual;
            }
            Thread.sleep(200);
        }
        return actual;
    }

    @Test
    void eventoPublicadoEsConsumidoYElCorreoQuedaEnviado() throws InterruptedException {
        EmailEnvio envio = notificar(301L, "paciente1@example.com", 0);

        EmailEnvio enviado = esperarEstado(envio, EstadoEnvio.ENVIADO);

        assertThat(enviado.getEstadoEnvio()).isEqualTo(EstadoEnvio.ENVIADO);
        assertThat(enviado.getIntentos()).isZero();
    }

    @Test
    void trasFallosTransitoriosDelSmtp_losReintentosLoConsiguen() throws InterruptedException {
        EmailEnvio envio = notificar(302L, "paciente2@example.com", 2);

        EmailEnvio enviado = esperarEstado(envio, EstadoEnvio.ENVIADO);

        assertThat(enviado.getEstadoEnvio()).isEqualTo(EstadoEnvio.ENVIADO);
        assertThat(enviado.getIntentos()).isEqualTo(2);
    }

    @Test
    void agotadosLosReintentos_vaAlDeadLetterTopicYQuedaEnError() throws InterruptedException {
        Map<String, Object> propiedades = KafkaTestUtils.consumerProps(broker, "comprobador-dlt", false);
        propiedades.put("auto.offset.reset", "earliest");
        try (Consumer<String, String> consumidor = new DefaultKafkaConsumerFactory<>(propiedades,
                new StringDeserializer(), new StringDeserializer()).createConsumer()) {
            broker.consumeFromAnEmbeddedTopic(consumidor, KafkaConfig.TOPICO_EMAILS_DLT);

            EmailEnvio envio = notificar(303L, "paciente3@example.com", 100);
            EmailEnvio fallida = esperarEstado(envio, EstadoEnvio.ERROR);

            assertThat(fallida.getEstadoEnvio()).isEqualTo(EstadoEnvio.ERROR);
            assertThat(fallida.getErrorDetalle()).contains("emails.DLT");
            ConsumerRecord<String, String> enDlt = KafkaTestUtils.getSingleRecord(consumidor,
                    KafkaConfig.TOPICO_EMAILS_DLT, Duration.ofSeconds(30));
            assertThat(enDlt.value()).contains("\"emailEnvioId\":" + envio.getId());
            assertThat(new String(enDlt.headers().lastHeader("kafka_dlt-exception-message").value()))
                    .contains("SMTP no disponible");
        }
    }

    /**
     * Mejora 9: el mensaje RecordatorioCita que KIE Server publica (CloudEvent en texto) llega por su tópico, app-web
     * reenvía la invitación por el tópico emails y el SMTP recibe el recordatorio.
     */
    @Test
    void elRecordatorioDelProcesoLlegaComoCloudEventYAcabaEnElCorreo() throws Exception {
        EmailEnvio envio = notificar(304L, "paciente4@example.com", 0);
        esperarEstado(envio, EstadoEnvio.ENVIADO);
        // Entregada hace dos días y sin respuesta
        jdbc.update("update email_envio set fecha_envio = ? where id = ?", LocalDateTime.now().minusDays(2),
                envio.getId());

        try (Producer<String, String> productor = new DefaultKafkaProducerFactory<>(KafkaTestUtils.producerProps(broker),
                new StringSerializer(), new StringSerializer()).createProducer()) {
            productor.send(new ProducerRecord<>(KafkaConfig.TOPICO_RECORDATORIO_CITA,
                    "{\"specversion\":\"1.0\",\"time\":\"2026-12-01T10:00:00.000+0000\",\"id\":\"1\",\"type\":\"empty\","
                            + "\"source\":\"/process/exercise-prescription.PrescripcionEjercicio/304\"}")).get();
        }

        Instant limite = Instant.now().plus(Duration.ofSeconds(40));
        while (Instant.now().isBefore(limite)
                && emailEnvioRepository.findById(envio.getId()).orElseThrow().getRecordatorios() == 0) {
            Thread.sleep(200);
        }
        assertThat(emailEnvioRepository.findById(envio.getId()).orElseThrow().getRecordatorios()).isEqualTo(1);
        assertThat(asuntos).contains(EmailService.ASUNTO_RECORDATORIO + " -> paciente4@example.com");
    }
}

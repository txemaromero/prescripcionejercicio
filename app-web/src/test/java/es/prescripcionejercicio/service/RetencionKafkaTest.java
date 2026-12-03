package es.prescripcionejercicio.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.Config;
import org.apache.kafka.common.config.ConfigResource;
import org.apache.kafka.common.config.TopicConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import es.prescripcionejercicio.config.KafkaConfig;

/**
 * Plazo de conservación de los mensajes: el broker crea los tópicos sin él (como un despliegue anterior) y, al
 * arrancar, app-web les aplica app.kafka.retencion-horas (168 h por defecto).
 */
@SpringBootTest
@ActiveProfiles("test")
@EmbeddedKafka(partitions = 1, topics = {KafkaConfig.TOPICO_EMAILS, KafkaConfig.TOPICO_EMAILS_DLT})
@TestPropertySource(properties = {
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.kafka.admin.auto-create=true"
})
class RetencionKafkaTest {

    @Autowired
    private EmbeddedKafkaBroker broker;

    @Test
    void losTopicosYaCreadosConservanLosMensajesSieteDias() throws Exception {
        String sieteDias = String.valueOf(Duration.ofHours(168).toMillis());
        try (AdminClient admin = AdminClient.create(
                Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBrokersAsString()))) {
            for (String topico : List.of(KafkaConfig.TOPICO_EMAILS, KafkaConfig.TOPICO_EMAILS_DLT)) {
                ConfigResource recurso = new ConfigResource(ConfigResource.Type.TOPIC, topico);
                Config configuracion = admin.describeConfigs(List.of(recurso)).all().get().get(recurso);
                assertThat(configuracion.get(TopicConfig.RETENTION_MS_CONFIG).value()).as(topico).isEqualTo(sieteDias);
            }
        }
    }
}

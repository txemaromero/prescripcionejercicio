package es.prescripcionejercicio.config;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.config.TopicConfig;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.Serializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.kafka.autoconfigure.KafkaConfigBuilder;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.util.backoff.FixedBackOff;

import es.prescripcionejercicio.service.EmailEnvioService;
import es.prescripcionejercicio.service.RecuperadorNotificaciones;

/**
 * Tópicos de notificaciones y manejo de errores del consumidor: reintentos con backoff exponencial y,
 * al agotarlos (o si el mensaje no se puede deserializar), publicación en el Dead Letter Topic.
 */
@Configuration
@EnableScheduling
public class KafkaConfig {

    public static final String TOPICO_EMAILS = "emails";
    public static final String TOPICO_EMAILS_DLT = TOPICO_EMAILS + ".DLT";
    /** Mejora 9: mensajes de los temporizadores del proceso que publica KIE Server (ver docker-compose.yml). */
    public static final String TOPICO_RECORDATORIO_CITA = "proceso.recordatorio-cita";
    public static final String TOPICO_TAREA_VENCIDA = "proceso.tarea-vencida";
    public static final String FACTORIA_EVENTOS_PROCESO = "eventosProcesoFactory";

    /**
     * Los mensajes llevan datos de contacto del paciente: se conservan app.kafka.retencion-horas (RGPD). Con
     * spring.kafka.admin.modify-topic-configs el plazo se aplica también a los tópicos ya creados.
     */
    @Bean
    public NewTopic topicoEmails(@Value("${app.kafka.retencion-horas:168}") long horas) {
        return TopicBuilder.name(TOPICO_EMAILS).partitions(1).replicas(1)
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(Duration.ofHours(horas).toMillis()))
                .build();
    }

    @Bean
    public NewTopic topicoEmailsDlt(@Value("${app.kafka.retencion-horas:168}") long horas) {
        return TopicBuilder.name(TOPICO_EMAILS_DLT).partitions(1).replicas(1)
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(Duration.ofHours(horas).toMillis()))
                .build();
    }

    @Bean
    public NewTopic topicoRecordatorioCita(@Value("${app.kafka.retencion-horas:168}") long horas) {
        return TopicBuilder.name(TOPICO_RECORDATORIO_CITA).partitions(1).replicas(1)
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(Duration.ofHours(horas).toMillis()))
                .build();
    }

    @Bean
    public NewTopic topicoTareaVencida(@Value("${app.kafka.retencion-horas:168}") long horas) {
        return TopicBuilder.name(TOPICO_TAREA_VENCIDA).partitions(1).replicas(1)
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(Duration.ofHours(horas).toMillis()))
                .build();
    }

    /**
     * Consumidor de los mensajes del proceso (CloudEvents en JSON, leídos como texto). Si KIE Server no responde al
     * tratarlos, dos reintentos espaciados y después se descartan: el siguiente temporizador vuelve a avisar.
     */
    @Bean(FACTORIA_EVENTOS_PROCESO)
    public ConcurrentKafkaListenerContainerFactory<String, String> eventosProcesoFactory(KafkaProperties kafkaProperties) {
        Map<String, Object> configuracion = KafkaConfigBuilder.of(kafkaProperties).consumer().build();
        configuracion.put(ConsumerConfig.GROUP_ID_CONFIG, "app-web-proceso");
        ConcurrentKafkaListenerContainerFactory<String, String> factoria = new ConcurrentKafkaListenerContainerFactory<>();
        factoria.setConsumerFactory(new DefaultKafkaConsumerFactory<>(configuracion, new StringDeserializer(),
                new StringDeserializer()));
        factoria.setCommonErrorHandler(new DefaultErrorHandler(new FixedBackOff(5000L, 2)));
        return factoria;
    }

    @Bean
    public DefaultErrorHandler kafkaErrorHandler(KafkaProperties kafkaProperties, EmailEnvioService emailEnvioService,
                                                 @Value("${app.kafka.reintentos.max:3}") int maxReintentos,
                                                 @Value("${app.kafka.reintentos.intervalo-ms:1000}") long intervalo) {
        // Plantilla propia para el DLT: los eventos se serializan en JSON y los mensajes ilegibles se
        // reenvían con sus bytes originales (fallos de deserialización)
        Map<Class<?>, Serializer<?>> serializadores = new LinkedHashMap<>();
        serializadores.put(byte[].class, new ByteArraySerializer());
        serializadores.put(Object.class, new JacksonJsonSerializer<>());
        KafkaTemplate<String, Object> plantillaDlt = new KafkaTemplate<>(new DefaultKafkaProducerFactory<String, Object>(
                KafkaConfigBuilder.of(kafkaProperties).producer().build(), new StringSerializer(),
                new DelegatingByTypeSerializer(serializadores, true)));
        // Destino explícito (por defecto spring-kafka usaría "emails-dlt"); partición -1: la elige el productor
        RecuperadorNotificaciones recuperador = new RecuperadorNotificaciones(emailEnvioService,
                new DeadLetterPublishingRecoverer(plantillaDlt,
                        (registro, excepcion) -> new TopicPartition(TOPICO_EMAILS_DLT, -1)));

        ExponentialBackOffWithMaxRetries espera = new ExponentialBackOffWithMaxRetries(maxReintentos);
        espera.setInitialInterval(intervalo);
        espera.setMultiplier(2.0);
        espera.setMaxInterval(intervalo * 8);
        return new DefaultErrorHandler(recuperador, espera);
    }
}

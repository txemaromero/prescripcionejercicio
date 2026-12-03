package es.prescripcionejercicio.model;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;

import static org.assertj.core.api.Assertions.assertThat;

/** Formato JSON del evento del tópico "emails". */
class EventoEmailJsonTest {

    @Test
    void serializacionConElFormatoAcordado() {
        EventoEmail evento = new EventoEmail("Lucía", "Martínez García", "paciente@example.com", 28L,
                "8bf660bd-1d7f-4f6e-9a39-2f6d3c1b0a11");

        try (JacksonJsonSerializer<EventoEmail> serializador = new JacksonJsonSerializer<>();
             JacksonJsonDeserializer<EventoEmail> deserializador = new JacksonJsonDeserializer<>(EventoEmail.class)) {
            byte[] bytes = serializador.serialize("emails", evento);

            assertThat(new String(bytes, StandardCharsets.UTF_8)).isEqualTo(
                    "{\"nombre\":\"Lucía\",\"apellidos\":\"Martínez García\",\"email\":\"paciente@example.com\","
                            + "\"emailEnvioId\":28,\"tokenRespuesta\":\"8bf660bd-1d7f-4f6e-9a39-2f6d3c1b0a11\"}");
            assertThat(deserializador.deserialize("emails", bytes)).isEqualTo(evento);
        }
    }

    @Test
    void elRecordatorioAnadeSoloSuMarca() {
        EventoEmail recordatorio = new EventoEmail("Lucía", "Martínez García", "paciente@example.com", 28L,
                "8bf660bd-1d7f-4f6e-9a39-2f6d3c1b0a11", true);

        try (JacksonJsonSerializer<EventoEmail> serializador = new JacksonJsonSerializer<>();
             JacksonJsonDeserializer<EventoEmail> deserializador = new JacksonJsonDeserializer<>(EventoEmail.class)) {
            byte[] bytes = serializador.serialize("emails", recordatorio);

            assertThat(new String(bytes, StandardCharsets.UTF_8)).endsWith(
                    "\"tokenRespuesta\":\"8bf660bd-1d7f-4f6e-9a39-2f6d3c1b0a11\",\"recordatorio\":true}");
            assertThat(deserializador.deserialize("emails", bytes).esRecordatorio()).isTrue();
        }
    }
}

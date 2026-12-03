package es.prescripcionejercicio;

import static es.prescripcionejercicio.DatosPrueba.instancia;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import es.prescripcionejercicio.entity.EmailEnvio;
import es.prescripcionejercicio.entity.EstadoEnvio;
import es.prescripcionejercicio.kie.ClienteKie;
import es.prescripcionejercicio.repository.EjercicioRepository;
import es.prescripcionejercicio.repository.EmailEnvioRepository;

/**
 * Mejora 18: app-web contra PostgreSQL 16.14 y Kafka 4.2.0 reales (las mismas versiones que docker-compose.yml), en
 * contenedores (Testcontainers): migraciones de Flyway y validación de Hibernate en PostgreSQL, notificación de cita
 * por un broker Kafka real con los datos cifrados en reposo e imágenes del catálogo en bytea. KIE Server y el
 * servidor de correo se simulan. Sin Docker, la clase se omite.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("contenedores")
@Testcontainers(disabledWithoutDocker = true)
class ContenedoresTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16.14");

    @Container
    @ServiceConnection
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.2.0");

    private static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==");

    @MockitoBean
    private ClienteKie clienteKie;

    @MockitoBean
    private JavaMailSender correo;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EmailEnvioRepository notificaciones;

    @Autowired
    private EjercicioRepository ejercicios;

    @Test
    void lasMigracionesCreanElEsquemaQueHibernateValida() {
        // El contexto arranca con ddl-auto=validate: las entidades coinciden con el esquema de las migraciones
        List<String> versiones = jdbc.queryForList(
                "select version from flyway_historial_app_web where success order by installed_rank", String.class);
        assertThat(versiones).containsExactly("1", "2", "3", "4", "5", "6", "7", "8");
        assertThat(jdbc.queryForObject("select version()", String.class)).startsWith("PostgreSQL 16.14");
    }

    @Test
    void laInvitacionDeCitaPasaPorKafkaYSeGuardaCifrada() throws Exception {
        when(clienteKie.tarea(1801L)).thenReturn(
                instancia(1801, "EvaluacionMedica", "Evaluación médica", "InProgress", 180_001L));

        mockMvc.perform(post("/medico/tasks/1801/evaluacion-medica").with(csrf()).with(user("medico").roles("MEDICO"))
                        .param("nombre", "Lucía").param("apellidos", "Contenedores")
                        .param("email", "contenedores@example.com").param("necesitaRevisionFisio", "true"))
                .andExpect(redirectedUrl("/tasks"));

        // Productor -> tópico emails del broker real -> consumidor -> correo
        ArgumentCaptor<SimpleMailMessage> mensaje = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(correo, timeout(60_000)).send(mensaje.capture());
        assertThat(mensaje.getValue().getTo()).containsExactly("contenedores@example.com");
        assertThat(mensaje.getValue().getText()).contains("/respuesta/confirmar?token=");
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(notificaciones.findAll())
                .filteredOn(e -> e.getProcessInstanceId() == 180_001L)
                .singleElement().extracting(EmailEnvio::getEstadoEnvio).isEqualTo(EstadoEnvio.ENVIADO));

        // En PostgreSQL, el email y el nombre solo están cifrados; la huella permite buscarlos
        Map<String, Object> fila = jdbc.queryForMap(
                "select nombre_paciente, email_destino, email_hash from email_envio where process_instance_id = ?",
                180_001L);
        assertThat((String) fila.get("email_destino")).doesNotContain("contenedores@example.com");
        assertThat((String) fila.get("nombre_paciente")).doesNotContain("Lucía");
        assertThat((String) fila.get("email_hash")).hasSize(64);
    }

    @Test
    void lasImagenesDelCatalogoSeGuardanEnBytea() throws Exception {
        Long id = ejercicios.findAll().get(0).getId();

        mockMvc.perform(multipart("/admin/catalogo/ejercicios/{id}/imagen", id)
                        .file(new MockMultipartFile("imagen", "ejercicio.png", "image/png", PNG))
                        .with(csrf()).with(user("admin").roles("ADMIN")))
                .andExpect(status().is3xxRedirection());

        assertThat(jdbc.queryForObject(
                "select data_type from information_schema.columns where table_name = 'ejercicio_imagen'"
                        + " and column_name = 'contenido'", String.class)).isEqualTo("bytea");
        mockMvc.perform(get("/catalogo/ejercicios/{id}/imagen", id))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(content().bytes(PNG));
    }
}

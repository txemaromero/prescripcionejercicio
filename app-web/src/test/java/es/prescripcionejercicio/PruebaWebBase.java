package es.prescripcionejercicio;

import static org.mockito.Mockito.when;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import es.prescripcionejercicio.kie.ClienteKie;
import es.prescripcionejercicio.service.EmailKafkaProducer;

/**
 * Contexto completo de app-web sin infraestructura externa: H2 en memoria y cliente de KIE Server,
 * JavaMailSender y productor Kafka simulados con Mockito. Todas las pruebas web comparten este contexto.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class PruebaWebBase {

    protected static final String CONTAINER = "exercise-prescription_1.0.0-SNAPSHOT";
    protected static final String PROCESO = "exercise-prescription.PrescripcionEjercicio";

    @Autowired
    protected MockMvc mockMvc;

    @MockitoBean
    protected ClienteKie clienteKie;

    @MockitoBean
    protected JavaMailSender javaMailSender;

    @MockitoBean
    protected EmailKafkaProducer emailKafkaProducer;

    /** Los correos con archivo de calendario (mejora 11) se construyen como MimeMessage. */
    @BeforeEach
    void mensajesMime() {
        when(javaMailSender.createMimeMessage()).thenAnswer(invocacion -> new MimeMessage((Session) null));
        when(clienteKie.getContenedor()).thenReturn(CONTAINER);
    }
}

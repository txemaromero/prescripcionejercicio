package es.prescripcionejercicio.resumenapi;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import es.prescripcionejercicio.resumenapi.dto.ResumenResponse;
import es.prescripcionejercicio.resumenapi.web.ClaveApiFilter;

/**
 * Mejora 18: resumen-api contra PostgreSQL 16.14 real en un contenedor (Testcontainers): migraciones de Flyway y
 * validación de Hibernate, la misma fecha en el alta y en la consulta (precisión de PostgreSQL), datos cifrados en
 * reposo y supresión por email. Sin Docker, la clase se omite.
 */
@AutoConfigureRestTestClient
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("contenedores")
@Testcontainers(disabledWithoutDocker = true)
class ContenedoresTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16.14");

    @Autowired
    private RestTestClient sinClave;

    @Autowired
    private JdbcTemplate jdbc;

    private RestTestClient rest;

    @BeforeEach
    void claveDeApi() {
        rest = sinClave.mutate().defaultHeader(ClaveApiFilter.CABECERA, "clave-de-prueba").build();
    }

    private EntityExchangeResult<ResumenResponse> publicar(long processInstanceId, String email) {
        return rest.post().uri("/api/resumenes").contentType(MediaType.APPLICATION_JSON).body(Map.of(
                        "processInstanceId", processInstanceId, "nombrePaciente", "Lucía",
                        "apellidosPaciente", "Contenedores", "emailPaciente", email, "nombrePlan", "Plan en PostgreSQL",
                        "duracionSemanas", 8, "frecuenciaSemanal", 3, "ejerciciosSeleccionados", "Caminata suave"))
                .exchange().returnResult(ResumenResponse.class);
    }

    @Test
    void lasMigracionesCreanElEsquemaQueHibernateValida() {
        List<String> versiones = jdbc.queryForList(
                "select version from flyway_historial_resumen_api where success order by installed_rank", String.class);
        assertThat(versiones).containsExactly("1", "2", "3");
        assertThat(jdbc.queryForObject("select version()", String.class)).startsWith("PostgreSQL 16.14");
    }

    @Test
    void elAltaYLaConsultaDevuelvenLoMismoConLosDatosCifradosEnReposo() {
        EntityExchangeResult<ResumenResponse> alta = publicar(7101L, "postgres.titular@example.com");
        assertThat(alta.getStatus()).isEqualTo(HttpStatus.CREATED);
        ResumenResponse creado = alta.getResponseBody();

        // La fecha de creación sale igual de PostgreSQL (microsegundos) que en la respuesta del alta
        ResumenResponse consultado = rest.get().uri("/api/resumenes/" + creado.tokenAcceso()).exchange()
                .returnResult(ResumenResponse.class).getResponseBody();
        assertThat(consultado).isEqualTo(creado);

        Map<String, Object> fila = jdbc.queryForMap(
                "select nombre_paciente, email_paciente, email_hash from resumen_entrenamiento where token_acceso = ?",
                creado.tokenAcceso());
        assertThat((String) fila.get("email_paciente")).doesNotContain("postgres.titular@example.com");
        assertThat((String) fila.get("nombre_paciente")).doesNotContain("Lucía");
        assertThat((String) fila.get("email_hash")).hasSize(64);
    }

    @Test
    void laSupresionPorEmailBorraSusResumenesDePostgreSQL() {
        ResumenResponse propio = publicar(7201L, "postgres.supresion@example.com").getResponseBody();
        ResumenResponse ajeno = publicar(7202L, "postgres.otro@example.com").getResponseBody();

        rest.post().uri("/api/privacidad/supresion").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("email", "Postgres.Supresion@Example.com")).exchange()
                .expectStatus().isOk();

        assertThat(jdbc.queryForObject("select count(*) from resumen_entrenamiento where token_acceso = ?",
                Integer.class, propio.tokenAcceso())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from resumen_entrenamiento where token_acceso = ?",
                Integer.class, ajeno.tokenAcceso())).isOne();
    }
}

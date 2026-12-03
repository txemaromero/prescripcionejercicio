package es.prescripcionejercicio.client;

import java.io.IOException;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import es.prescripcionejercicio.model.CrearResumenRequest;
import es.prescripcionejercicio.model.ResumenResponse;
import es.prescripcionejercicio.model.ResumenTitular;

import static es.prescripcionejercicio.DatosPrueba.JSON_RESUMEN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** ResumenApiClient frente a un resumen-api simulado con MockRestServiceServer. */
class ResumenApiClientTest {

    private MockRestServiceServer servidor;
    private ResumenApiClient cliente;

    @BeforeEach
    void preparar() {
        RestClient.Builder builder = RestClient.builder();
        servidor = MockRestServiceServer.bindTo(builder).build();
        cliente = new ResumenApiClient(builder, "http://localhost:9091", "clave-compartida");
    }

    private static CrearResumenRequest peticion() {
        return new CrearResumenRequest(9999L, "Lucía", "Martínez García", "paciente@example.com",
                "Plan inicial de movilidad y fuerza lumbar", 8, 3, "Calentar 5 minutos",
                "Progresar según tolerancia", "Movilidad de cadera\nPuente de glúteo");
    }

    @Test
    void crearResumen_201_devuelveElTokenYLosDatos() {
        servidor.expect(requestTo("http://localhost:9091/api/resumenes"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(ResumenApiClient.CABECERA_CLAVE, "clave-compartida"))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.processInstanceId").value(9999))
                .andExpect(jsonPath("$.duracionSemanas").value(8))
                .andExpect(jsonPath("$.ejerciciosSeleccionados").value("Movilidad de cadera\nPuente de glúteo"))
                .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(JSON_RESUMEN));

        ResumenResponse resumen = cliente.crearResumen(peticion());

        assertThat(resumen.getTokenAcceso()).isEqualTo("8bf660bd-1d7f-4f6e-9a39-2f6d3c1b0a11");
        assertThat(resumen.getFechaCreacion()).hasToString("2026-08-29T18:41:39.729448");
        assertThat(resumen.getListaEjercicios()).containsExactly("Movilidad de cadera", "Puente de glúteo");
        servidor.verify();
    }

    @Test
    void crearResumen_200NoEsSuficiente() {
        servidor.expect(requestTo("http://localhost:9091/api/resumenes"))
                .andRespond(withSuccess(JSON_RESUMEN, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> cliente.crearResumen(peticion()))
                .isInstanceOf(ResumenApiException.class).hasMessageContaining("200");
    }

    @Test
    void crearResumen_errorDelServidor_lanzaResumenApiException() {
        servidor.expect(requestTo("http://localhost:9091/api/resumenes")).andRespond(withServerError());

        assertThatThrownBy(() -> cliente.crearResumen(peticion())).isInstanceOf(ResumenApiException.class);
    }

    @Test
    void crearResumen_servicioCaido_lanzaResumenApiException() {
        servidor.expect(requestTo("http://localhost:9091/api/resumenes"))
                .andRespond(withException(new IOException("Connection refused")));

        assertThatThrownBy(() -> cliente.crearResumen(peticion()))
                .isInstanceOf(ResumenApiException.class).hasMessageContaining("Connection refused");
    }

    @Test
    void consultarResumen_existente() {
        servidor.expect(requestTo("http://localhost:9091/api/resumenes/abc"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(ResumenApiClient.CABECERA_CLAVE, "clave-compartida"))
                .andRespond(withSuccess(JSON_RESUMEN, MediaType.APPLICATION_JSON));

        ResumenApiClient.Consulta consulta = cliente.consultarResumen("abc");

        assertThat(consulta.estado()).isEqualTo(ResumenApiClient.Estado.DISPONIBLE);
        assertThat(consulta.resumen().getNombrePlan()).isEqualTo("Plan inicial de movilidad y fuerza lumbar");
    }

    @Test
    void consultarResumen_404_noExiste_y410_noDisponible() {
        servidor.expect(requestTo("http://localhost:9091/api/resumenes/no-existe")).andRespond(withResourceNotFound());
        servidor.expect(requestTo("http://localhost:9091/api/resumenes/revocado")).andRespond(withStatus(HttpStatus.GONE));

        assertThat(cliente.consultarResumen("no-existe").estado()).isEqualTo(ResumenApiClient.Estado.NO_EXISTE);
        assertThat(cliente.consultarResumen("revocado").estado()).isEqualTo(ResumenApiClient.Estado.NO_DISPONIBLE);
    }

    @Test
    void revocarResumen_204_y404() {
        servidor.expect(requestTo("http://localhost:9091/api/resumenes/abc"))
                .andExpect(method(HttpMethod.DELETE))
                .andExpect(header(ResumenApiClient.CABECERA_CLAVE, "clave-compartida"))
                .andRespond(withNoContent());
        servidor.expect(requestTo("http://localhost:9091/api/resumenes/no-existe")).andRespond(withResourceNotFound());

        assertThat(cliente.revocarResumen("abc")).isTrue();
        assertThat(cliente.revocarResumen("no-existe")).isFalse();
    }

    @Test
    void consultarTitular_enviaElEmailEnElCuerpoYDevuelveSusResumenes() {
        servidor.expect(requestTo("http://localhost:9091/api/privacidad/consulta"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(ResumenApiClient.CABECERA_CLAVE, "clave-compartida"))
                .andExpect(jsonPath("$.email").value("paciente@example.com"))
                .andRespond(withSuccess("""
                        [{"id": 3, "processInstanceId": 9999, "version": 2, "nombrePaciente": "Lucía",
                          "apellidosPaciente": "Martínez García", "emailPaciente": "paciente@example.com",
                          "nombrePlan": "Plan de fuerza", "duracionSemanas": 8, "frecuenciaSemanal": 3,
                          "ejerciciosSeleccionados": "Plancha", "fechaCreacion": "2026-11-20T10:00:00",
                          "fechaExpiracion": "2027-11-20T10:00:00", "fechaRevocacion": null}]
                        """, MediaType.APPLICATION_JSON));

        List<ResumenTitular> resumenes = cliente.consultarTitular("paciente@example.com");

        assertThat(resumenes).singleElement().satisfies(r -> {
            assertThat(r.processInstanceId()).isEqualTo(9999L);
            assertThat(r.version()).isEqualTo(2);
            assertThat(r.nombrePlan()).isEqualTo("Plan de fuerza");
        });
        servidor.verify();
    }

    @Test
    void suprimirTitular_devuelveLosResumenesBorradosYUnErrorEsResumenApiException() {
        servidor.expect(requestTo("http://localhost:9091/api/privacidad/supresion"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.email").value("paciente@example.com"))
                .andRespond(withSuccess("{\"resumenesBorrados\": 2}", MediaType.APPLICATION_JSON));
        servidor.expect(requestTo("http://localhost:9091/api/privacidad/supresion"))
                .andRespond(withServerError());

        assertThat(cliente.suprimirTitular("paciente@example.com")).isEqualTo(2);
        assertThatThrownBy(() -> cliente.suprimirTitular("paciente@example.com"))
                .isInstanceOf(ResumenApiException.class);
        servidor.verify();
    }
}

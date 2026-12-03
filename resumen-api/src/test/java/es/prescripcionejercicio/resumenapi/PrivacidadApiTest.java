package es.prescripcionejercicio.resumenapi;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import es.prescripcionejercicio.resumenapi.dto.ResumenResponse;
import es.prescripcionejercicio.resumenapi.web.ClaveApiFilter;

/** Derechos del paciente: consulta y supresión de sus resúmenes por email (POST con clave de API). */
@AutoConfigureRestTestClient
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class PrivacidadApiTest {

    private static final ParameterizedTypeReference<List<Map<String, Object>>> LISTA = new ParameterizedTypeReference<>() {
    };
    private static final ParameterizedTypeReference<Map<String, Object>> MAPA = new ParameterizedTypeReference<>() {
    };

    @Autowired
    private RestTestClient sinClave;

    private RestTestClient rest;

    @BeforeEach
    void claveDeApi() {
        rest = sinClave.mutate().defaultHeader(ClaveApiFilter.CABECERA, "clave-de-prueba").build();
    }

    private static RestTestClient.ResponseSpec post(RestTestClient cliente, String ruta, Map<String, Object> cuerpo) {
        return cliente.post().uri(ruta).contentType(MediaType.APPLICATION_JSON).body(cuerpo).exchange();
    }

    private ResumenResponse publicar(long processInstanceId, String email, String plan) {
        return post(rest, "/api/resumenes", Map.of(
                "processInstanceId", processInstanceId, "nombrePaciente", "Lucía", "apellidosPaciente", "Martínez García",
                "emailPaciente", email, "nombrePlan", plan, "duracionSemanas", 8, "frecuenciaSemanal", 3,
                "ejerciciosSeleccionados", "Caminata suave")).returnResult(ResumenResponse.class).getResponseBody();
    }

    private EntityExchangeResult<List<Map<String, Object>>> consultar(String email) {
        return post(rest, "/api/privacidad/consulta", Map.of("email", email)).returnResult(LISTA);
    }

    private HttpStatus estadoDe(String ruta) {
        return HttpStatus.valueOf(rest.get().uri(ruta).exchange().returnResult(String.class).getStatus().value());
    }

    @Test
    void laConsultaDevuelveSoloLosResumenesDelPacienteSinElTokenDelEnlace() {
        publicar(5101L, "titular.consulta@example.com", "Plan A");
        publicar(5101L, "titular.consulta@example.com", "Plan A revisado");
        publicar(5102L, "otra.persona@example.com", "Plan B");

        // La búsqueda no distingue mayúsculas, como la huella
        EntityExchangeResult<List<Map<String, Object>>> respuesta = consultar("Titular.Consulta@Example.com");

        assertThat(respuesta.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(respuesta.getResponseBody()).extracting(r -> r.get("nombrePlan"))
                .containsExactly("Plan A", "Plan A revisado");
        assertThat(respuesta.getResponseBody()).allSatisfy(r -> {
            assertThat(r).doesNotContainKeys("tokenAcceso", "emailHash");
            assertThat(r.get("emailPaciente")).isEqualTo("titular.consulta@example.com");
        });
    }

    @Test
    void laSupresionBorraTodosSusResumenesYSusEnlacesDejanDeFuncionar() {
        ResumenResponse primero = publicar(5201L, "titular.supresion@example.com", "Plan C");
        publicar(5202L, "titular.supresion@example.com", "Plan D");
        ResumenResponse ajeno = publicar(5203L, "se.queda@example.com", "Plan E");

        EntityExchangeResult<Map<String, Object>> respuesta = post(rest, "/api/privacidad/supresion",
                Map.of("email", "titular.supresion@example.com")).returnResult(MAPA);

        assertThat(respuesta.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(respuesta.getResponseBody()).containsEntry("resumenesBorrados", 2);
        assertThat(consultar("titular.supresion@example.com").getResponseBody()).isEmpty();
        assertThat(estadoDe("/api/resumenes/" + primero.tokenAcceso())).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(estadoDe("/api/resumenes/" + ajeno.tokenAcceso())).isEqualTo(HttpStatus.OK);
    }

    @Test
    void sinEmailValidoDevuelve400YSinClaveDeApi401() {
        post(rest, "/api/privacidad/consulta", Map.of("email", "no-es-un-email")).expectStatus().isBadRequest();
        post(sinClave, "/api/privacidad/supresion", Map.of("email", "titular.supresion@example.com"))
                .expectStatus().isUnauthorized();
    }
}

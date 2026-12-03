package es.prescripcionejercicio.resumenapi;

import java.time.LocalDateTime;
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
import es.prescripcionejercicio.resumenapi.entity.ResumenEntrenamiento;
import es.prescripcionejercicio.resumenapi.repository.ResumenEntrenamientoRepository;
import es.prescripcionejercicio.resumenapi.web.ClaveApiFilter;

import static org.assertj.core.api.Assertions.assertThat;

/** Contexto completo con H2: alta, consulta por token y 404 con el JSON de error estándar de Spring. */
@AutoConfigureRestTestClient
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ResumenApiIntegracionTest {

    private static final ParameterizedTypeReference<Map<String, Object>> MAPA = new ParameterizedTypeReference<>() {
    };

    /** Cliente sin la clave de API (rutas públicas o peticiones rechazadas). */
    @Autowired
    private RestTestClient sinClave;

    @Autowired
    private ResumenEntrenamientoRepository repository;

    private RestTestClient rest;

    @BeforeEach
    void claveDeApi() {
        rest = sinClave.mutate().defaultHeader(ClaveApiFilter.CABECERA, "clave-de-prueba").build();
    }

    private <T> EntityExchangeResult<T> get(RestTestClient cliente, String ruta, Class<T> tipo) {
        return cliente.get().uri(ruta).exchange().returnResult(tipo);
    }

    private EntityExchangeResult<Map<String, Object>> getMapa(RestTestClient cliente, String ruta) {
        return cliente.get().uri(ruta).exchange().returnResult(MAPA);
    }

    private EntityExchangeResult<ResumenResponse> alta(Map<String, Object> peticion) {
        return rest.post().uri("/api/resumenes").contentType(MediaType.APPLICATION_JSON).body(peticion).exchange()
                .returnResult(ResumenResponse.class);
    }

    private ResumenResponse publicar(long processInstanceId, String plan) {
        return alta(Map.of(
                "processInstanceId", processInstanceId, "nombrePaciente", "Lucía",
                "apellidosPaciente", "Martínez García", "emailPaciente", "paciente@example.com",
                "nombrePlan", plan, "duracionSemanas", 8, "frecuenciaSemanal", 3,
                "ejerciciosSeleccionados", "Caminata suave")).getResponseBody();
    }

    private ResumenResponse crearResumen() {
        return publicar(4242L, "Plan de prueba");
    }

    @Test
    void revocarElEnlace_laConsultaDevuelve410() {
        ResumenResponse creado = crearResumen();

        EntityExchangeResult<Void> revocado = rest.delete().uri("/api/resumenes/" + creado.tokenAcceso()).exchange()
                .returnResult(Void.class);
        EntityExchangeResult<Map<String, Object>> consulta = getMapa(rest, "/api/resumenes/" + creado.tokenAcceso());

        assertThat(revocado.getStatus()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(consulta.getStatus()).isEqualTo(HttpStatus.GONE);
        assertThat(consulta.getResponseBody()).containsEntry("status", 410);
    }

    @Test
    void enlaceCaducado_devuelve410() {
        ResumenResponse creado = crearResumen();
        ResumenEntrenamiento guardado = repository.findByTokenAcceso(creado.tokenAcceso()).orElseThrow();
        guardado.setFechaExpiracion(LocalDateTime.now().minusDays(1));
        repository.save(guardado);

        assertThat(get(rest, "/api/resumenes/" + creado.tokenAcceso(), String.class).getStatus())
                .isEqualTo(HttpStatus.GONE);
    }

    @Test
    void nuevoResumen_caducaAlAnio() {
        ResumenResponse creado = crearResumen();
        ResumenEntrenamiento guardado = repository.findByTokenAcceso(creado.tokenAcceso()).orElseThrow();
        assertThat(guardado.getFechaExpiracion()).isEqualTo(guardado.getFechaCreacion().plusDays(365));
    }

    @Test
    void sinClaveDeApi_devuelve401ConErrorEstandar() {
        EntityExchangeResult<Map<String, Object>> respuesta = getMapa(sinClave, "/api/resumenes/cualquiera");

        assertThat(respuesta.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(respuesta.getResponseBody()).containsEntry("status", 401).containsKey("timestamp");
    }

    @Test
    void salud_esPublicaSinClaveDeApi() {
        EntityExchangeResult<String> salud = get(sinClave, "/actuator/health", String.class);
        EntityExchangeResult<String> liveness = get(sinClave, "/actuator/health/liveness", String.class);
        EntityExchangeResult<String> info = get(sinClave, "/actuator/info", String.class);

        assertThat(salud.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(salud.getResponseBody()).contains("\"status\":\"UP\"").doesNotContain("components");
        assertThat(liveness.getResponseBody()).contains("\"status\":\"UP\"");
        assertThat(info.getResponseBody()).contains("\"nombre\":\"resumen-api\"");
        assertThat(get(sinClave, "/api/resumenes/no-existe", String.class).getStatus())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void versionado_cadaPublicacionDeLaInstanciaEsUnaVersionNueva() {
        ResumenResponse v1 = publicar(5151L, "Plan inicial");
        ResumenResponse v2 = publicar(5151L, "Plan revisado");
        ResumenResponse otra = publicar(5152L, "Plan de otra instancia");
        assertThat(v1.version()).isEqualTo(1);
        assertThat(v2.version()).isEqualTo(2);
        assertThat(otra.version()).isEqualTo(1);
        assertThat(v2.tokenUltimaVersion()).isNull();

        // La versión antigua sigue accesible e indica cuál es la vigente
        ResumenResponse antigua = get(rest, "/api/resumenes/" + v1.tokenAcceso(), ResumenResponse.class)
                .getResponseBody();
        assertThat(antigua.version()).isEqualTo(1);
        assertThat(antigua.ultimaVersion()).isEqualTo(2);
        assertThat(antigua.tokenUltimaVersion()).isEqualTo(v2.tokenAcceso());
        ResumenResponse vigente = get(rest, "/api/resumenes/" + v2.tokenAcceso(), ResumenResponse.class)
                .getResponseBody();
        assertThat(vigente.ultimaVersion()).isEqualTo(2);
        assertThat(vigente.tokenUltimaVersion()).isNull();

        // Si la nueva se revoca, la antigua vuelve a ser la última disponible
        rest.delete().uri("/api/resumenes/" + v2.tokenAcceso()).exchange().expectStatus().isNoContent();
        ResumenResponse trasRevocar = get(rest, "/api/resumenes/" + v1.tokenAcceso(), ResumenResponse.class)
                .getResponseBody();
        assertThat(trasRevocar.ultimaVersion()).isEqualTo(1);
        assertThat(trasRevocar.tokenUltimaVersion()).isNull();
    }

    @Test
    void registrosAnterioresAlVersionado_cuentanComoVersion1() {
        ResumenResponse creado = publicar(5153L, "Plan antiguo");
        repository.findByTokenAcceso(creado.tokenAcceso()).ifPresent(r -> {
            org.springframework.test.util.ReflectionTestUtils.setField(r, "version", null);
            repository.save(r);
        });

        assertThat(get(rest, "/api/resumenes/" + creado.tokenAcceso(), ResumenResponse.class).getResponseBody()
                .version()).isEqualTo(1);
        assertThat(publicar(5153L, "Plan nuevo").version()).isEqualTo(2);
    }

    @Test
    void crearYConsultarPorToken() {
        Map<String, Object> peticion = Map.of(
                "processInstanceId", 9999,
                "nombrePaciente", "Lucía",
                "apellidosPaciente", "Martínez García",
                "emailPaciente", "paciente@example.com",
                "nombrePlan", "Plan inicial de movilidad y fuerza lumbar",
                "duracionSemanas", 8,
                "frecuenciaSemanal", 3,
                "indicacionesGenerales", "Calentar 5 minutos antes de empezar",
                "observacionesEntrenador", "Progresar según tolerancia",
                "ejerciciosSeleccionados", "Movilidad de cadera\nPuente de glúteo");

        EntityExchangeResult<ResumenResponse> creado = alta(peticion);

        assertThat(creado.getStatus()).isEqualTo(HttpStatus.CREATED);
        ResumenResponse cuerpo = creado.getResponseBody();
        assertThat(cuerpo).isNotNull();
        assertThat(cuerpo.tokenAcceso()).matches("[0-9a-f-]{36}");
        assertThat(cuerpo.fechaCreacion()).isNotNull();
        assertThat(creado.getResponseHeaders().getLocation()).hasToString("/api/resumenes/" + cuerpo.tokenAcceso());

        EntityExchangeResult<ResumenResponse> consultado =
                get(rest, "/api/resumenes/" + cuerpo.tokenAcceso(), ResumenResponse.class);
        assertThat(consultado.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(consultado.getResponseBody()).isEqualTo(cuerpo);
    }

    @Test
    void tokenInexistente_devuelve404ConErrorEstandar() {
        EntityExchangeResult<Map<String, Object>> respuesta = getMapa(rest, "/api/resumenes/token-inexistente");

        assertThat(respuesta.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(respuesta.getResponseBody())
                .containsKeys("timestamp", "status", "error", "path")
                .containsEntry("status", 404)
                .containsEntry("error", "Not Found")
                .containsEntry("path", "/api/resumenes/token-inexistente");
    }

    @Test
    void peticionInvalida_devuelve400() {
        rest.post().uri("/api/resumenes").contentType(MediaType.APPLICATION_JSON).body("{\"nombrePaciente\":\"\"}")
                .exchange()
                .expectStatus().isBadRequest();
    }
}

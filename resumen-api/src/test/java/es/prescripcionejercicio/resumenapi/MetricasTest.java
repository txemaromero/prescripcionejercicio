package es.prescripcionejercicio.resumenapi;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.client.RestTestClient;

import es.prescripcionejercicio.resumenapi.web.ClaveApiFilter;

/** Mejora 17: métricas para Prometheus, solo con el token de METRICAS_TOKEN. */
@AutoConfigureMetrics
@AutoConfigureRestTestClient
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "app.metricas.token=token-de-prueba")
@ActiveProfiles("test")
class MetricasTest {

    @Autowired
    private RestTestClient cliente;

    @Test
    void sinTokenOConOtroNoHayMetricas() {
        cliente.get().uri("/actuator/prometheus").exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().valueEquals(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        cliente.get().uri("/actuator/prometheus").header(HttpHeaders.AUTHORIZATION, "Bearer otro").exchange()
                .expectStatus().isUnauthorized();
        // La clave de la API tampoco vale
        cliente.get().uri("/actuator/prometheus").header(ClaveApiFilter.CABECERA, "clave-de-prueba").exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void conElTokenPrometheusLeeLasPeticionesDeLaApi() {
        cliente.get().uri("/api/resumenes/no-existe").header(ClaveApiFilter.CABECERA, "clave-de-prueba").exchange()
                .expectStatus().isNotFound();

        String metricas = cliente.get().uri("/actuator/prometheus")
                .header(HttpHeaders.AUTHORIZATION, "Bearer token-de-prueba").exchange()
                .expectStatus().isOk()
                .returnResult(String.class).getResponseBody();

        assertThat(metricas)
                .contains("http_server_requests_seconds_count{application=\"resumen-api\"")
                .contains("uri=\"/api/resumenes/{token}\"")
                .contains("jvm_memory_used_bytes")
                .contains("hikaricp_connections");
    }
}

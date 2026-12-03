package es.prescripcionejercicio.client;

import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import es.prescripcionejercicio.model.CrearResumenRequest;
import es.prescripcionejercicio.model.ResumenResponse;
import es.prescripcionejercicio.model.ResumenTitular;

/** Cliente REST de resumen-api (RestClient), autenticado con la clave compartida X-API-Key. */
@Component
public class ResumenApiClient {

    public static final String CABECERA_CLAVE = "X-API-Key";

    /** Resultado de consultar un resumen por su token. */
    public enum Estado { DISPONIBLE, NO_EXISTE, NO_DISPONIBLE }

    public record Consulta(Estado estado, ResumenResponse resumen) {
    }

    private final RestClient restClient;

    public ResumenApiClient(RestClient.Builder builder, @Value("${resumen.api.url}") String baseUrl,
                            @Value("${resumen.api.clave:}") String clave) {
        builder.baseUrl(baseUrl);
        if (!clave.isBlank()) {
            builder.defaultHeader(CABECERA_CLAVE, clave);
        }
        this.restClient = builder.build();
    }

    /** POST /api/resumenes: devuelve el resumen creado solo si la respuesta es 201 Created. */
    public ResumenResponse crearResumen(CrearResumenRequest peticion) {
        try {
            return restClient.post()
                    .uri("/api/resumenes")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(peticion)
                    .exchange((request, response) -> {
                        if (response.getStatusCode().value() != HttpStatus.CREATED.value()) {
                            throw new ResumenApiException(
                                    "resumen-api respondió " + response.getStatusCode().value() + " en lugar de 201");
                        }
                        ResumenResponse creado = response.bodyTo(ResumenResponse.class);
                        if (creado == null || creado.getTokenAcceso() == null) {
                            throw new ResumenApiException("resumen-api no devolvió el token de acceso");
                        }
                        return creado;
                    });
        } catch (RestClientException e) {
            throw new ResumenApiException("No se pudo conectar con resumen-api: " + e.getMessage(), e);
        }
    }

    /** GET /api/resumenes/{token}: 404 → NO_EXISTE; 410 (caducado o revocado) → NO_DISPONIBLE. */
    public Consulta consultarResumen(String token) {
        try {
            return restClient.get()
                    .uri("/api/resumenes/{token}", token)
                    .accept(MediaType.APPLICATION_JSON)
                    .exchange((request, response) -> {
                        int codigo = response.getStatusCode().value();
                        if (codigo == HttpStatus.NOT_FOUND.value()) {
                            return new Consulta(Estado.NO_EXISTE, null);
                        }
                        if (codigo == HttpStatus.GONE.value()) {
                            return new Consulta(Estado.NO_DISPONIBLE, null);
                        }
                        if (!response.getStatusCode().is2xxSuccessful()) {
                            throw new ResumenApiException("resumen-api respondió " + codigo);
                        }
                        return new Consulta(Estado.DISPONIBLE, response.bodyTo(ResumenResponse.class));
                    });
        } catch (RestClientException e) {
            throw new ResumenApiException("No se pudo conectar con resumen-api: " + e.getMessage(), e);
        }
    }

    /** DELETE /api/resumenes/{token}: revoca el enlace del paciente; false si no existe. */
    public boolean revocarResumen(String token) {
        try {
            return restClient.delete()
                    .uri("/api/resumenes/{token}", token)
                    .exchange((request, response) -> {
                        int codigo = response.getStatusCode().value();
                        if (codigo == HttpStatus.NOT_FOUND.value()) {
                            return false;
                        }
                        if (!response.getStatusCode().is2xxSuccessful()) {
                            throw new ResumenApiException("resumen-api respondió " + codigo);
                        }
                        return true;
                    });
        } catch (RestClientException e) {
            throw new ResumenApiException("No se pudo conectar con resumen-api: " + e.getMessage(), e);
        }
    }

    /** POST /api/privacidad/consulta: resúmenes del paciente con ese email (el email va en el cuerpo). */
    public List<ResumenTitular> consultarTitular(String email) {
        try {
            List<ResumenTitular> resumenes = restClient.post()
                    .uri("/api/privacidad/consulta")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(Map.of("email", email))
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<ResumenTitular>>() {
                    });
            return resumenes == null ? List.of() : resumenes;
        } catch (RestClientException e) {
            throw new ResumenApiException("No se pudieron consultar los resúmenes del paciente: " + e.getMessage(), e);
        }
    }

    /** POST /api/privacidad/supresion: borra los resúmenes del paciente con ese email y devuelve cuántos eran. */
    public int suprimirTitular(String email) {
        try {
            Map<String, Integer> resultado = restClient.post()
                    .uri("/api/privacidad/supresion")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(Map.of("email", email))
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Integer>>() {
                    });
            if (resultado == null || resultado.get("resumenesBorrados") == null) {
                throw new ResumenApiException("resumen-api no indicó cuántos resúmenes borró");
            }
            return resultado.get("resumenesBorrados");
        } catch (RestClientException e) {
            throw new ResumenApiException("No se pudieron suprimir los resúmenes del paciente: " + e.getMessage(), e);
        }
    }
}

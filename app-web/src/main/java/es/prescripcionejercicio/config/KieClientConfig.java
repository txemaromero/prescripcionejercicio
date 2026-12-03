package es.prescripcionejercicio.config;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.function.Supplier;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.ObjectMapper;

import es.prescripcionejercicio.kie.ClienteKie;

/** Cliente REST de KIE Server (mejora 15: propio, sobre RestClient de Spring). */
@Configuration
@EnableConfigurationProperties(KieProperties.class)
public class KieClientConfig {

    @Bean
    public ClienteKie clienteKie(KieProperties propiedades, ObjectProvider<ProveedorTokenKie> tokens, ObjectMapper json,
                                 RestClient.Builder constructor) {
        return crearCliente(propiedades, tokens.getIfAvailable(), json, constructor);
    }

    /**
     * Modo bd (sin proveedor de tokens): wbadmin con autenticación básica, y el usuario de cada operación en el
     * parámetro user. Modo oidc: en cada petición, el token del usuario en curso o el de la cuenta de servicio.
     * Mejora 17: con el constructor de Spring Boot, cada llamada queda en las métricas (http.client.requests) y en
     * la traza de la petición que la origina.
     */
    static ClienteKie crearCliente(KieProperties propiedades, ProveedorTokenKie tokens, ObjectMapper json,
                                   RestClient.Builder constructor) {
        String basica = "Basic " + Base64.getEncoder().encodeToString(
                (propiedades.user() + ":" + propiedades.password()).getBytes(StandardCharsets.UTF_8));
        Supplier<String> autorizacion = tokens == null ? () -> basica : () -> "Bearer " + tokens.tokenActual();
        Duration espera = Duration.ofMillis(propiedades.timeout());
        JdkClientHttpRequestFactory fabrica = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(espera).build());
        fabrica.setReadTimeout(espera);
        RestClient rest = constructor.clone()
                .baseUrl(propiedades.url())
                .requestFactory(fabrica)
                .requestInterceptor((peticion, cuerpo, ejecucion) -> {
                    peticion.getHeaders().set(HttpHeaders.AUTHORIZATION, autorizacion.get());
                    return ejecucion.execute(peticion, cuerpo);
                })
                .build();
        return new ClienteKie(rest, json, propiedades.containerId(), propiedades.processId());
    }
}

package es.prescripcionejercicio.config;

/**
 * Token con el que app-web llama a KIE Server en modo oidc: el del usuario de la petición en curso o, si no hay
 * ninguno (respuesta del paciente, tareas programadas, consumidor de Kafka), el de la cuenta de servicio de app-web.
 */
public interface ProveedorTokenKie {

    String tokenActual();
}

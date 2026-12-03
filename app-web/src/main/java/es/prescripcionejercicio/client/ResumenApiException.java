package es.prescripcionejercicio.client;

/** resumen-api no está disponible o no respondió lo esperado. */
public class ResumenApiException extends RuntimeException {

    public ResumenApiException(String mensaje) {
        super(mensaje);
    }

    public ResumenApiException(String mensaje, Throwable causa) {
        super(mensaje, causa);
    }
}

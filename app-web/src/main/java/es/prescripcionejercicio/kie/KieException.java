package es.prescripcionejercicio.kie;

/** Error al llamar a KIE Server: código HTTP de la respuesta, o null si no se pudo contactar con él. */
public class KieException extends RuntimeException {

    private final Integer codigo;

    /** Sin conexión con KIE Server (sin código HTTP). */
    public KieException(String mensaje) {
        this(mensaje, (Integer) null);
    }

    public KieException(String mensaje, Integer codigo) {
        super(mensaje);
        this.codigo = codigo;
    }

    public KieException(String mensaje, Throwable causa) {
        super(mensaje, causa);
        this.codigo = null;
    }

    /** Código HTTP de la respuesta (null: sin conexión). */
    public Integer getCodigo() {
        return codigo;
    }

    public boolean noEncontrado() {
        return codigo != null && codigo == 404;
    }
}

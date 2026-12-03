package es.prescripcionejercicio.kie;

/** Instancia de proceso de KIE Server y su estado (constantes de jBPM). */
public record InstanciaProceso(Long id, Integer estado) {

    public static final int PENDIENTE = 0;
    public static final int ACTIVA = 1;
    public static final int COMPLETADA = 2;
    public static final int CANCELADA = 3;
    public static final int SUSPENDIDA = 4;
}

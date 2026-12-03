package es.prescripcionejercicio.service;

import org.springframework.stereotype.Component;

import es.prescripcionejercicio.entity.EstadoEnvio;
import es.prescripcionejercicio.entity.TipoNotificacion;
import es.prescripcionejercicio.repository.EmailEnvioRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * Mejora 17: métricas del proceso para Prometheus (/actuator/prometheus), además de las de Spring Boot (peticiones
 * HTTP, llamadas a KIE Server y resumen-api, Kafka, JVM, base de datos):
 * <ul>
 * <li>prescripcion_eventos_total{accion}: cada evento de la auditoría (procesos iniciados, respuestas del paciente,
 * citas reprogramadas, sesiones registradas, tareas vencidas...).</li>
 * <li>prescripcion_tareas_completadas_total{tarea}: tareas completadas por tipo (TaskName del BPMN).</li>
 * <li>prescripcion_notificaciones_total{tipo, estado}: correos enviados o fallidos por tipo.</li>
 * <li>prescripcion_notificaciones_pendientes{estado}: notificaciones en PENDIENTE o ERROR (se consulta en cada lectura).</li>
 * </ul>
 */
@Component
public class MetricasProceso {

    public static final String EVENTOS = "prescripcion.eventos";
    public static final String TAREAS_COMPLETADAS = "prescripcion.tareas.completadas";
    public static final String NOTIFICACIONES = "prescripcion.notificaciones";
    public static final String NOTIFICACIONES_PENDIENTES = "prescripcion.notificaciones.pendientes";

    private final MeterRegistry registro;

    public MetricasProceso(MeterRegistry registro, EmailEnvioRepository notificaciones) {
        this.registro = registro;
        for (EstadoEnvio estado : new EstadoEnvio[] {EstadoEnvio.PENDIENTE, EstadoEnvio.ERROR}) {
            Gauge.builder(NOTIFICACIONES_PENDIENTES, notificaciones, r -> r.countByEstadoEnvio(estado))
                    .description("Notificaciones sin enviar, por estado")
                    .tag("estado", estado.name())
                    .register(registro);
        }
    }

    public void evento(String accion) {
        registro.counter(EVENTOS, "accion", accion).increment();
    }

    public void tareaCompletada(String taskName) {
        registro.counter(TAREAS_COMPLETADAS, "tarea", taskName == null ? "desconocida" : taskName).increment();
    }

    public void notificacion(TipoNotificacion tipo, EstadoEnvio estado) {
        registro.counter(NOTIFICACIONES, "tipo", tipo.name(), "estado", estado.name()).increment();
    }
}

package es.prescripcionejercicio.service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import es.prescripcionejercicio.config.KafkaConfig;

/**
 * Mejora 9: mensajes que lanzan los temporizadores del proceso y que KIE Server publica en Kafka con su extensión de
 * Kafka (CloudEvents en JSON; la instancia va en "source": /process/{proceso}/{instancia}).
 * <ul>
 * <li>RecordatorioCita: se reenvía la invitación si el paciente sigue sin responder.</li>
 * <li>TareaVencida: se avisa al administrador de las tareas pendientes fuera de plazo.</li>
 * </ul>
 */
@Service
public class EventosProcesoConsumer {

    public static final String ACCION_RECORDATORIO = "RECORDATORIO_CITA";

    private static final Logger log = LoggerFactory.getLogger(EventosProcesoConsumer.class);
    private static final Pattern INSTANCIA = Pattern.compile("/process/[^/]+/(\\d+)$");

    private final EmailEnvioService emailEnvioService;
    private final TareasVencidasService tareasVencidas;
    private final AuditoriaService auditoria;
    private final ObjectMapper json;

    public EventosProcesoConsumer(EmailEnvioService emailEnvioService, TareasVencidasService tareasVencidas,
                                  AuditoriaService auditoria, ObjectMapper json) {
        this.emailEnvioService = emailEnvioService;
        this.tareasVencidas = tareasVencidas;
        this.auditoria = auditoria;
        this.json = json;
    }

    @KafkaListener(topics = KafkaConfig.TOPICO_RECORDATORIO_CITA, containerFactory = KafkaConfig.FACTORIA_EVENTOS_PROCESO,
            autoStartup = "${app.kafka.listener.auto-startup:true}")
    public void recordatorioCita(String evento) {
        Long instancia = instancia(evento);
        if (instancia == null) {
            return;
        }
        emailEnvioService.recordar(instancia).ifPresentOrElse(
                envio -> auditoria.registrar("sistema", ACCION_RECORDATORIO, "Notificación " + envio.getId(), instancia),
                () -> log.info("Recordatorio de la instancia {} no necesario (ya respondió o sin enlaces vigentes)",
                        instancia));
    }

    @KafkaListener(topics = KafkaConfig.TOPICO_TAREA_VENCIDA, containerFactory = KafkaConfig.FACTORIA_EVENTOS_PROCESO,
            autoStartup = "${app.kafka.listener.auto-startup:true}")
    public void tareaVencida(String evento) {
        Long instancia = instancia(evento);
        if (instancia != null) {
            tareasVencidas.avisar(instancia);
        }
    }

    /** Instancia del CloudEvent; null (y se descarta) si el mensaje no tiene el formato esperado. */
    Long instancia(String evento) {
        try {
            JsonNode nodo = json.readTree(evento);
            Matcher m = INSTANCIA.matcher(nodo.path("source").asString(""));
            if (m.find()) {
                return Long.valueOf(m.group(1));
            }
        } catch (JacksonException e) {
            log.warn("Mensaje del proceso que no es JSON: se descarta ({})", e.getOriginalMessage());
            return null;
        }
        log.warn("Mensaje del proceso sin instancia en \"source\": se descarta");
        return null;
    }
}

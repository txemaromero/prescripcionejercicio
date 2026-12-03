package es.prescripcionejercicio.service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import es.prescripcionejercicio.kie.ClienteKie;
import es.prescripcionejercicio.kie.KieException;
import es.prescripcionejercicio.kie.ResumenTarea;

/**
 * Mejora 9: aviso de tareas vencidas (mensaje TareaVencida del temporizador del proceso). Busca en KIE Server las
 * tareas de la instancia que siguen pendientes pasado el plazo (variable plazoTareaVencida), deja constancia en la
 * auditoría (TAREA_VENCIDA, enlazada al proceso) y, si hay dirección configurada, avisa al administrador por correo.
 */
@Service
public class TareasVencidasService {

    public static final String ACCION = "TAREA_VENCIDA";

    private static final Logger log = LoggerFactory.getLogger(TareasVencidasService.class);
    private static final List<String> PENDIENTES = List.of("Ready", "Reserved", "InProgress");
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    /** Margen entre la creación de la tarea y la de su temporizador. */
    private static final Duration MARGEN = Duration.ofMinutes(1);

    private final ClienteKie kie;
    private final AuditoriaService auditoria;
    private final EmailService email;
    private final String emailAdministrador;

    public TareasVencidasService(ClienteKie kie, AuditoriaService auditoria, EmailService email,
                                 @Value("${app.avisos.email-administrador:}") String emailAdministrador) {
        this.kie = kie;
        this.auditoria = auditoria;
        this.email = email;
        this.emailAdministrador = emailAdministrador.trim();
    }

    /** Devuelve las tareas vencidas avisadas. Si KIE Server no responde, la excepción hace que Kafka lo reintente. */
    public List<ResumenTarea> avisar(Long processInstanceId) {
        List<ResumenTarea> pendientes = kie.tareasDeInstancia(processInstanceId, PENDIENTES, 0, 20);
        Duration plazo = plazo(processInstanceId);
        LocalDateTime ahora = LocalDateTime.now();
        List<ResumenTarea> vencidas = pendientes.stream()
                .filter(t -> plazo == null || t.creada() == null || !t.creada().isAfter(ahora.minus(plazo).plus(MARGEN)))
                .collect(Collectors.toList());
        if (vencidas.isEmpty()) {
            log.info("Aviso de tarea vencida de la instancia {} sin tareas pendientes fuera de plazo", processInstanceId);
            return vencidas;
        }
        for (ResumenTarea tarea : vencidas) {
            auditoria.registrar("sistema", ACCION, descripcion(tarea), processInstanceId);
        }
        if (!emailAdministrador.isEmpty()) {
            try {
                email.enviarAviso(emailAdministrador, "Tareas vencidas en el proceso " + processInstanceId,
                        "Estas tareas del proceso " + processInstanceId + " siguen pendientes fuera de plazo:\n"
                                + vencidas.stream().map(t -> "- " + descripcion(t)).collect(Collectors.joining("\n"))
                                + "\n\nComo administrador puedes abrirlas en " + email.getBaseUrl() + "/admin\n");
            } catch (RuntimeException e) {
                log.warn("No se pudo avisar por correo de las tareas vencidas de la instancia {}: {}", processInstanceId,
                        e.getMessage());
            }
        }
        log.info("Tareas vencidas de la instancia {}: {}", processInstanceId, vencidas.size());
        return vencidas;
    }

    /** Plazo de la instancia; null si no se puede leer (se avisa de todas sus tareas pendientes). */
    private Duration plazo(Long processInstanceId) {
        try {
            Object valor = kie.variable(processInstanceId, "plazoTareaVencida");
            return valor == null ? null : Duration.parse(valor.toString());
        } catch (DateTimeParseException | KieException e) {
            log.warn("No se pudo leer el plazo de la instancia {}: {}", processInstanceId, e.getMessage());
            return null;
        }
    }

    private static String descripcion(ResumenTarea tarea) {
        String asignada = tarea.propietario() == null ? "sin asignar" : "asignada a " + tarea.propietario();
        return "%s (tarea %d, %s) pendiente desde el %s".formatted(tarea.nombre(), tarea.id(), asignada,
                tarea.creada() == null ? "?" : tarea.creada().format(FECHA));
    }
}

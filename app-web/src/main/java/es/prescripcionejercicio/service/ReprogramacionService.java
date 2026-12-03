package es.prescripcionejercicio.service;

import java.time.LocalDateTime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import es.prescripcionejercicio.entity.EmailEnvio;
import es.prescripcionejercicio.entity.EstadoRespuesta;
import es.prescripcionejercicio.kie.ClienteKie;

/**
 * Puente entre la respuesta del paciente y el subproceso de reprogramación del BPMN: cuando pide otra fecha,
 * se envía a su instancia la señal SolicitudNuevaCita, que crea la tarea "Reprogramar cita" (fisio1/admin).
 * Cada solicitud genera como mucho una señal; si KIE Server no responde, queda pendiente y se reintenta.
 */
@Service
public class ReprogramacionService {

    public static final String SENAL_NUEVA_CITA = "SolicitudNuevaCita";

    private static final Logger log = LoggerFactory.getLogger(ReprogramacionService.class);

    private final ClienteKie kie;
    private final EmailEnvioService emailEnvioService;
    private final AuditoriaService auditoriaService;

    public ReprogramacionService(ClienteKie kie, EmailEnvioService emailEnvioService,
                                 AuditoriaService auditoriaService) {
        this.kie = kie;
        this.emailEnvioService = emailEnvioService;
        this.auditoriaService = auditoriaService;
    }

    /**
     * Envía la señal si la respuesta abre una reprogramación: el paciente pide otra fecha o cancela la cita, o fisio1
     * registra que no acudió (mejora 10). Devuelve true solo si esta llamada la ha entregado.
     */
    public boolean solicitar(EmailEnvio envio) {
        if (!envio.getEstadoRespuesta().abreReprogramacion() || envio.isRevocado()
                || envio.getFechaSenal() != null || !emailEnvioService.reservarSenal(envio.getId())) {
            return false;
        }
        try {
            kie.enviarSenal(envio.getProcessInstanceId(), SENAL_NUEVA_CITA);
        } catch (RuntimeException e) {
            emailEnvioService.liberarSenal(envio.getId());
            log.warn("No se pudo enviar la señal {} a la instancia {} (se reintentará): {}", SENAL_NUEVA_CITA,
                    envio.getProcessInstanceId(), e.getMessage());
            return false;
        }
        log.info("Señal {} enviada a la instancia {} (notificación {})", SENAL_NUEVA_CITA,
                envio.getProcessInstanceId(), envio.getId());
        // La ausencia la registra fisio1 (su evento es AUSENCIA_REGISTRADA); el resto, el paciente
        auditoriaService.registrar(envio.getEstadoRespuesta() == EstadoRespuesta.NO_ACUDIO ? "sistema"
                        : AuditoriaService.PACIENTE, "REPROGRAMACION_SOLICITADA",
                "Instancia " + envio.getProcessInstanceId() + " (notificación " + envio.getId() + "): "
                        + envio.getEstadoRespuesta().getMotivo(),
                envio.getProcessInstanceId());
        return true;
    }

    /** Reintenta las señales pendientes de solicitudes aún vigentes (enlace sin revocar ni caducar). */
    public int reintentarPendientes() {
        LocalDateTime ahora = LocalDateTime.now();
        int entregadas = 0;
        for (EmailEnvio envio : emailEnvioService.solicitudesSinSenal()) {
            // Una ausencia se registra tras la cita, cuando el enlace ya puede haber caducado
            boolean vigente = envio.getEstadoRespuesta() == EstadoRespuesta.NO_ACUDIO || !envio.isCaducado(ahora);
            if (vigente && solicitar(envio)) {
                entregadas++;
            }
        }
        return entregadas;
    }
}

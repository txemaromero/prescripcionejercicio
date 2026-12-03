package es.prescripcionejercicio.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Tolerancia a caídas de Kafka, del SMTP o de KIE Server: cada cierto tiempo vuelve a publicar las
 * notificaciones que quedaron en ERROR (hasta app.notificaciones.max-republicaciones veces cada una) y
 * reenvía las señales de nueva cita que no llegaron al proceso.
 */
@Component
@ConditionalOnProperty(name = "app.notificaciones.reintento-habilitado", havingValue = "true", matchIfMissing = true)
public class ReintentoNotificaciones {

    private static final Logger log = LoggerFactory.getLogger(ReintentoNotificaciones.class);

    private final EmailEnvioService emailEnvioService;
    private final ReprogramacionService reprogramacionService;
    private final int maxRepublicaciones;

    public ReintentoNotificaciones(EmailEnvioService emailEnvioService, ReprogramacionService reprogramacionService,
                                   @Value("${app.notificaciones.max-republicaciones:5}") int maxRepublicaciones) {
        this.emailEnvioService = emailEnvioService;
        this.reprogramacionService = reprogramacionService;
        this.maxRepublicaciones = maxRepublicaciones;
    }

    @Scheduled(initialDelayString = "${app.notificaciones.reintento-ms:300000}",
            fixedDelayString = "${app.notificaciones.reintento-ms:300000}")
    public void reintentar() {
        int republicadas = emailEnvioService.reintentarFallidas(maxRepublicaciones);
        if (republicadas > 0) {
            log.info("Reintento de notificaciones: {} republicada(s)", republicadas);
        }
        int senales = reprogramacionService.reintentarPendientes();
        if (senales > 0) {
            log.info("Reintento de señales de nueva cita: {} entregada(s)", senales);
        }
    }
}

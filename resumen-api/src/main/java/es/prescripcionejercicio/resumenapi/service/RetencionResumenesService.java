package es.prescripcionejercicio.resumenapi.service;

import java.time.LocalDateTime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import es.prescripcionejercicio.resumenapi.repository.ResumenEntrenamientoRepository;

/**
 * Plazo de conservación de los resúmenes publicados (RGPD): cada día (resumen.retencion.cron; "-" lo desactiva)
 * borra los creados hace más de resumen.retencion.dias, con todos sus datos del paciente y del plan.
 */
@Service
public class RetencionResumenesService {

    private static final Logger log = LoggerFactory.getLogger(RetencionResumenesService.class);

    private final ResumenEntrenamientoRepository repository;
    private final int dias;

    public RetencionResumenesService(ResumenEntrenamientoRepository repository,
                                     @Value("${resumen.retencion.dias:1825}") int dias) {
        this.repository = repository;
        this.dias = dias;
    }

    @Scheduled(cron = "${resumen.retencion.cron:0 45 3 * * *}")
    public void programada() {
        aplicar();
    }

    /** Número de resúmenes borrados. */
    public int aplicar() {
        int borrados = repository.borrarAnterioresA(LocalDateTime.now().minusDays(dias));
        if (borrados > 0) {
            log.info("Plazo de conservación aplicado: {} resumen(es) de más de {} días borrado(s)", borrados, dias);
        }
        return borrados;
    }
}

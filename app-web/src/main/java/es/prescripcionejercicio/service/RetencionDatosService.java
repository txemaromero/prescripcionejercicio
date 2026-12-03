package es.prescripcionejercicio.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import es.prescripcionejercicio.repository.EmailEnvioRepository;
import es.prescripcionejercicio.repository.EventoAuditoriaRepository;
import es.prescripcionejercicio.repository.SesionEntrenamientoRepository;

/**
 * Plazos de conservación (RGPD), aplicados cada día (app.retencion.cron; "-" lo desactiva):
 * <ul>
 * <li>Notificaciones (datos de contacto del paciente): se borran las que llevan app.retencion.notificaciones-dias
 * sin actividad, solo si su proceso ya terminó en KIE Server (las de un proceso en curso siguen siendo
 * necesarias, p. ej. para la cita confirmada). Si KIE Server no responde, se dejan para el día siguiente.</li>
 * <li>Auditoría: los eventos de más de app.retencion.auditoria-dias.</li>
 * </ul>
 * Las evaluaciones clínicas (variables del proceso) quedan en KIE Server, fuera de este borrado.
 */
@Service
public class RetencionDatosService {

    public static final String ACCION = "RETENCION";

    private static final Logger log = LoggerFactory.getLogger(RetencionDatosService.class);
    private static final int LOTE = 500;

    public record Resultado(int notificaciones, int instanciasEnCurso, int instanciasSinComprobar,
                            int eventosAuditoria, int sesiones) {
    }

    private final EmailEnvioRepository notificaciones;
    private final SesionEntrenamientoRepository sesiones;
    private final EventoAuditoriaRepository eventos;
    private final EstadoProcesos procesos;
    private final AuditoriaService auditoria;
    private final Clock reloj;
    private final int diasNotificaciones;
    private final int diasAuditoria;

    public RetencionDatosService(EmailEnvioRepository notificaciones, SesionEntrenamientoRepository sesiones,
            EventoAuditoriaRepository eventos,
            EstadoProcesos procesos, AuditoriaService auditoria, Clock reloj,
            @Value("${app.retencion.notificaciones-dias:365}") int diasNotificaciones,
            @Value("${app.retencion.auditoria-dias:730}") int diasAuditoria) {
        this.notificaciones = notificaciones;
        this.sesiones = sesiones;
        this.eventos = eventos;
        this.procesos = procesos;
        this.auditoria = auditoria;
        this.reloj = reloj;
        this.diasNotificaciones = diasNotificaciones;
        this.diasAuditoria = diasAuditoria;
    }

    @Scheduled(cron = "${app.retencion.cron:0 30 3 * * *}")
    public void programada() {
        aplicar();
    }

    public Resultado aplicar() {
        LocalDateTime ahora = LocalDateTime.now(reloj);
        LocalDateTime limiteNotificaciones = ahora.minusDays(diasNotificaciones);

        // Instancias con notificaciones caducadas: solo se borran las de procesos terminados
        List<Long> terminadas = new ArrayList<>();
        int enCurso = 0;
        int sinComprobar = 0;
        List<Long> candidatas = notificaciones.instanciasSinActividadDesde(limiteNotificaciones);
        for (int i = 0; i < candidatas.size(); i++) {
            EstadoProcesos.Estado estado = procesos.de(candidatas.get(i));
            if (estado == EstadoProcesos.Estado.SIN_CONEXION) {
                sinComprobar += candidatas.size() - i;   // se reintenta mañana
                break;
            }
            if (estado.terminado()) {
                terminadas.add(candidatas.get(i));
            } else if (estado == EstadoProcesos.Estado.EN_CURSO) {
                enCurso++;
            } else {
                sinComprobar++;
            }
        }
        int borradas = 0;
        for (int desde = 0; desde < terminadas.size(); desde += LOTE) {
            borradas += notificaciones.borrarSinActividadDesde(
                    terminadas.subList(desde, Math.min(desde + LOTE, terminadas.size())), limiteNotificaciones);
        }

        // Mejora 13: las sesiones registradas por el paciente siguen el mismo plazo que sus notificaciones
        List<Long> conSesiones = sesiones.instanciasConSesionesAnterioresA(limiteNotificaciones).stream()
                .filter(pid -> procesos.de(pid).terminado())
                .toList();
        int sesionesBorradas = 0;
        for (int desde = 0; desde < conSesiones.size(); desde += LOTE) {
            sesionesBorradas += sesiones.borrarAnterioresA(
                    conSesiones.subList(desde, Math.min(desde + LOTE, conSesiones.size())), limiteNotificaciones);
        }

        int eventosBorrados = eventos.borrarAnterioresA(ahora.minusDays(diasAuditoria));

        Resultado resultado = new Resultado(borradas, enCurso, sinComprobar, eventosBorrados, sesionesBorradas);
        if (borradas > 0 || eventosBorrados > 0 || sinComprobar > 0 || sesionesBorradas > 0) {
            String detalle = "Notificaciones borradas: %d (procesos en curso conservados: %d, sin comprobar: %d);"
                    .formatted(borradas, enCurso, sinComprobar)
                    + " eventos de auditoría borrados: %d".formatted(eventosBorrados)
                    + "; sesiones borradas: %d".formatted(sesionesBorradas);
            log.info("Plazos de conservación aplicados. {}", detalle);
            auditoria.registrar("sistema", ACCION, detalle);
        }
        return resultado;
    }
}

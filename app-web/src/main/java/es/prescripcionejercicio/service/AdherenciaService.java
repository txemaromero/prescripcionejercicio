package es.prescripcionejercicio.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.entity.SesionEntrenamiento;
import es.prescripcionejercicio.entity.TipoNotificacion;
import es.prescripcionejercicio.repository.EmailEnvioRepository;
import es.prescripcionejercicio.repository.SesionEntrenamientoRepository;

/**
 * Mejora 13: adherencia al entrenamiento. El paciente registra cada sesión desde el enlace de su resumen (una por
 * día) y el fisioterapeuta ve en el seguimiento las sesiones hechas frente a las previstas desde la publicación del
 * plan vigente (frecuencia semanal × semanas transcurridas, sin pasar de la duración).
 */
@Service
public class AdherenciaService {

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final int ULTIMAS = 10;

    public record Sesion(LocalDate fecha, int dolor, int esfuerzo, String comentario) {
    }

    /** Progreso desde el inicio del plan; porcentaje null mientras no haya sesiones previstas. */
    public record Progreso(LocalDate inicio, int registradas, int previstas, Integer porcentaje, Double dolorMedio,
                           Double esfuerzoMedio, List<Sesion> ultimas) {
    }

    private final SesionEntrenamientoRepository sesiones;
    private final EmailEnvioRepository notificaciones;
    private final Clock reloj;

    public AdherenciaService(SesionEntrenamientoRepository sesiones, EmailEnvioRepository notificaciones, Clock reloj) {
        this.sesiones = sesiones;
        this.notificaciones = notificaciones;
        this.reloj = reloj;
    }

    /** Registra la sesión; devuelve el motivo si no es válida. */
    @Transactional
    public Optional<String> registrar(Long processInstanceId, int version, LocalDate inicioPlan, LocalDate fecha,
                                      Integer dolor, Integer esfuerzo, String comentario) {
        LocalDate hoy = LocalDate.now(reloj);
        String limpio = comentario == null || comentario.isBlank() ? null : comentario.strip();
        if (fecha == null) {
            return Optional.of("Indica la fecha de la sesión.");
        }
        if (fecha.isAfter(hoy)) {
            return Optional.of("La sesión no puede ser de una fecha futura.");
        }
        if (inicioPlan != null && fecha.isBefore(inicioPlan)) {
            return Optional.of("La sesión no puede ser anterior a la publicación del plan (" + inicioPlan.format(FECHA)
                    + ").");
        }
        if (dolor == null || dolor < 0 || dolor > 10) {
            return Optional.of("Indica el dolor durante la sesión (0-10).");
        }
        if (esfuerzo == null || esfuerzo < 1 || esfuerzo > 10) {
            return Optional.of("Indica el esfuerzo percibido (1-10).");
        }
        if (limpio != null && limpio.length() > 500) {
            return Optional.of("El comentario no puede superar 500 caracteres.");
        }
        if (sesiones.existsByProcessInstanceIdAndFecha(processInstanceId, fecha)) {
            return Optional.of("Ya registraste una sesión el " + fecha.format(FECHA) + ".");
        }
        try {
            sesiones.saveAndFlush(new SesionEntrenamiento(processInstanceId, version, fecha, dolor, esfuerzo, limpio,
                    LocalDateTime.now(reloj)));
        } catch (DataIntegrityViolationException e) {
            // Dos envíos simultáneos del mismo día: la restricción única deja pasar solo uno
            return Optional.of("Ya registraste una sesión el " + fecha.format(FECHA) + ".");
        }
        return Optional.empty();
    }

    @Transactional(readOnly = true)
    public Progreso progreso(Long processInstanceId, LocalDate inicio, Integer frecuenciaSemanal,
                             Integer duracionSemanas) {
        List<SesionEntrenamiento> hechas =
                sesiones.findByProcessInstanceIdAndFechaGreaterThanEqualOrderByFechaDesc(processInstanceId, inicio);
        int previstas = previstas(inicio, LocalDate.now(reloj), frecuenciaSemanal, duracionSemanas);
        Integer porcentaje = previstas > 0
                ? (int) Math.min(100, Math.round(hechas.size() * 100.0 / previstas)) : null;
        Double dolor = hechas.isEmpty() ? null
                : hechas.stream().mapToInt(SesionEntrenamiento::getDolor).average().orElse(0);
        Double esfuerzo = hechas.isEmpty() ? null
                : hechas.stream().mapToInt(SesionEntrenamiento::getEsfuerzo).average().orElse(0);
        List<Sesion> ultimas = hechas.stream().limit(ULTIMAS)
                .map(s -> new Sesion(s.getFecha(), s.getDolor(), s.getEsfuerzo(), s.getComentario()))
                .toList();
        return new Progreso(inicio, hechas.size(), previstas, porcentaje, dolor, esfuerzo, ultimas);
    }

    /** Fecha de la última publicación del entrenamiento de la instancia (correo del resumen), si la hubo. */
    @Transactional(readOnly = true)
    public Optional<LocalDate> inicioPlan(Long processInstanceId) {
        return notificaciones.findFirstByProcessInstanceIdAndTipoOrderByFechaCreacionDescIdDesc(processInstanceId,
                TipoNotificacion.RESUMEN).map(envio -> envio.getFechaCreacion().toLocalDate());
    }

    /** Sesiones previstas hasta hoy: frecuencia semanal × semanas transcurridas, sin pasar de la duración. */
    static int previstas(LocalDate inicio, LocalDate hoy, Integer frecuenciaSemanal, Integer duracionSemanas) {
        if (inicio == null || frecuenciaSemanal == null || duracionSemanas == null || hoy.isBefore(inicio)) {
            return 0;
        }
        double semanas = Math.min(ChronoUnit.DAYS.between(inicio, hoy) / 7.0, duracionSemanas);
        return (int) Math.floor(semanas * frecuenciaSemanal);
    }
}

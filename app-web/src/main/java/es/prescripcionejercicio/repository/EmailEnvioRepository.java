package es.prescripcionejercicio.repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.entity.EmailEnvio;
import es.prescripcionejercicio.entity.EstadoEnvio;
import es.prescripcionejercicio.entity.EstadoRespuesta;
import es.prescripcionejercicio.entity.TipoNotificacion;

public interface EmailEnvioRepository extends JpaRepository<EmailEnvio, Long> {

    /** Invitación de cita (tipo null en los registros anteriores a la mejora 13.6). */
    String CITA = "(e.tipo is null or e.tipo = es.prescripcionejercicio.entity.TipoNotificacion.CITA)";

    /** Sin actividad (creación, envío ni respuesta) desde :limite. */
    String SIN_ACTIVIDAD = "e.fechaCreacion < :limite and (e.fechaEnvio is null or e.fechaEnvio < :limite)"
            + " and (e.fechaRespuesta is null or e.fechaRespuesta < :limite)";

    Optional<EmailEnvio> findByTokenRespuesta(String tokenRespuesta);

    /**
     * Notificaciones de cita de la instancia, la más reciente primero: la primera decide si la evaluación
     * física está disponible. Los correos del resumen no cuentan (tipo null = cita, registros antiguos).
     */
    @Query("select e from EmailEnvio e where e.processInstanceId = :pid"
            + " and (e.tipo is null or e.tipo = es.prescripcionejercicio.entity.TipoNotificacion.CITA)"
            + " order by e.fechaCreacion desc, e.id desc")
    List<EmailEnvio> citasDeLaInstancia(@Param("pid") Long processInstanceId);

    /** Notificaciones que se pueden volver a publicar tras un fallo de Kafka o SMTP. */
    List<EmailEnvio> findByEstadoEnvioOrderByIdAsc(EstadoEnvio estadoEnvio);

    /** Mejora 17: notificaciones en ese estado (métrica de pendientes). */
    long countByEstadoEnvio(EstadoEnvio estadoEnvio);

    /** Respuestas que abren una reprogramación y cuya señal aún no ha llegado a KIE Server. */
    List<EmailEnvio> findByEstadoRespuestaInAndFechaSenalIsNullOrderByIdAsc(Collection<EstadoRespuesta> estados);

    /** Reserva atómica de la señal: solo una petición concurrente obtiene 1. */
    @Modifying
    @Query("update EmailEnvio e set e.fechaSenal = :ahora where e.id = :id and e.fechaSenal is null")
    int reservarSenal(@Param("id") Long id, @Param("ahora") LocalDateTime ahora);

    @Modifying
    @Query("update EmailEnvio e set e.fechaSenal = null where e.id = :id")
    int liberarSenal(@Param("id") Long id);

    /** Instancias con alguna notificación sin actividad desde el límite. */
    @Query("select distinct e.processInstanceId from EmailEnvio e where " + SIN_ACTIVIDAD)
    List<Long> instanciasSinActividadDesde(@Param("limite") LocalDateTime limite);

    /** Borra las notificaciones sin actividad desde el límite de esas instancias. */
    @Transactional
    @Modifying
    @Query("delete from EmailEnvio e where e.processInstanceId in :pids and " + SIN_ACTIVIDAD)
    int borrarSinActividadDesde(@Param("pids") Collection<Long> processInstanceIds,
                                @Param("limite") LocalDateTime limite);

    /** Mejora 14: invitaciones de cita vigentes (no sustituidas) creadas desde la fecha, por respuesta. */
    @Query("select e.estadoRespuesta, count(e) from EmailEnvio e where " + CITA + " and e.fechaCreacion >= :desde"
            + " and (e.revocado is null or e.revocado = false) group by e.estadoRespuesta")
    List<Object[]> citasPorRespuestaDesde(@Param("desde") LocalDateTime desde);

    /** Mejora 14: invitaciones sustituidas por otra propuesta (reprogramaciones) desde la fecha. */
    @Query("select count(e) from EmailEnvio e where " + CITA + " and e.fechaCreacion >= :desde and e.revocado = true")
    long citasSustituidasDesde(@Param("desde") LocalDateTime desde);

    /** Mejora 14: recordatorios enviados (mejora 9) de las invitaciones creadas desde la fecha. */
    @Query("select coalesce(sum(e.recordatorios), 0) from EmailEnvio e where e.fechaCreacion >= :desde")
    long recordatoriosDesde(@Param("desde") LocalDateTime desde);

    /** Mejora 13: última notificación de ese tipo de la instancia (la del resumen marca el inicio del plan). */
    Optional<EmailEnvio> findFirstByProcessInstanceIdAndTipoOrderByFechaCreacionDescIdDesc(Long processInstanceId,
                                                                                          TipoNotificacion tipo);

    /** Notificaciones de un paciente, localizadas por la huella de su email. */
    List<EmailEnvio> findByEmailHashOrderByFechaCreacionAscIdAsc(String emailHash);

    @Transactional
    @Modifying
    @Query("delete from EmailEnvio e where e.emailHash = :huella")
    int borrarPorHuella(@Param("huella") String emailHash);
}

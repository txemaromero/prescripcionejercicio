package es.prescripcionejercicio.repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.entity.SesionEntrenamiento;

public interface SesionEntrenamientoRepository extends JpaRepository<SesionEntrenamiento, Long> {

    /** Sesiones de un proceso desde una fecha, la más reciente primero. */
    List<SesionEntrenamiento> findByProcessInstanceIdAndFechaGreaterThanEqualOrderByFechaDesc(Long processInstanceId,
                                                                                             LocalDate desde);

    boolean existsByProcessInstanceIdAndFecha(Long processInstanceId, LocalDate fecha);

    /** Mejora 14: sesiones registradas desde la fecha. */
    long countByFechaRegistroGreaterThanEqual(LocalDateTime desde);

    List<SesionEntrenamiento> findByProcessInstanceIdInOrderByFechaAsc(Collection<Long> processInstanceIds);

    @Transactional
    @Modifying
    @Query("delete from SesionEntrenamiento s where s.processInstanceId in :pids")
    int borrarDeInstancias(@Param("pids") Collection<Long> processInstanceIds);

    /** Mejora 13 (plazos de conservación): instancias con sesiones registradas antes del límite. */
    @Query("select distinct s.processInstanceId from SesionEntrenamiento s where s.fechaRegistro < :limite")
    List<Long> instanciasConSesionesAnterioresA(@Param("limite") LocalDateTime limite);

    @Transactional
    @Modifying
    @Query("delete from SesionEntrenamiento s where s.processInstanceId in :pids and s.fechaRegistro < :limite")
    int borrarAnterioresA(@Param("pids") Collection<Long> processInstanceIds, @Param("limite") LocalDateTime limite);
}

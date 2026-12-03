package es.prescripcionejercicio.resumenapi.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.resumenapi.entity.ResumenEntrenamiento;

public interface ResumenEntrenamientoRepository extends JpaRepository<ResumenEntrenamiento, Long> {

    Optional<ResumenEntrenamiento> findByTokenAcceso(String tokenAcceso);

    /** Versiones publicadas del entrenamiento de una instancia, la más reciente primero. */
    List<ResumenEntrenamiento> findByProcessInstanceIdOrderByFechaCreacionDescIdDesc(Long processInstanceId);

    @Transactional
    @Modifying
    @Query("delete from ResumenEntrenamiento r where r.fechaCreacion < :limite")
    int borrarAnterioresA(@Param("limite") LocalDateTime limite);

    /** Resúmenes de un paciente, localizados por la huella de su email. */
    List<ResumenEntrenamiento> findByEmailHashOrderByFechaCreacionAscIdAsc(String emailHash);

    @Transactional
    @Modifying
    @Query("delete from ResumenEntrenamiento r where r.emailHash = :huella")
    int borrarPorHuella(@Param("huella") String emailHash);
}

package es.prescripcionejercicio.repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.entity.EventoAuditoria;

public interface EventoAuditoriaRepository extends JpaRepository<EventoAuditoria, Long> {

    List<EventoAuditoria> findTop200ByOrderByFechaDescIdDesc();

    List<EventoAuditoria> findTop200ByUsuarioOrderByFechaDescIdDesc(String usuario);

    List<EventoAuditoria> findByAccionOrderByIdDesc(String accion);

    List<EventoAuditoria> findTop200ByAccionOrderByFechaDescIdDesc(String accion);

    List<EventoAuditoria> findTop200ByUsuarioAndAccionOrderByFechaDescIdDesc(String usuario, String accion);

    List<EventoAuditoria> findTop500ByProcessInstanceIdInOrderByFechaDescIdDesc(Collection<Long> processInstanceIds);

    @Transactional
    @Modifying
    @Query("delete from EventoAuditoria e where e.fecha < :limite")
    int borrarAnterioresA(@Param("limite") LocalDateTime limite);
}

package es.prescripcionejercicio.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import es.prescripcionejercicio.entity.TipoEjercicio;

public interface TipoEjercicioRepository extends JpaRepository<TipoEjercicio, Long> {

    List<TipoEjercicio> findAllByOrderByNombreAsc();

    boolean existsByNombreIgnoreCase(String nombre);

    boolean existsByNombreIgnoreCaseAndIdNot(String nombre, Long id);
}

package es.prescripcionejercicio.repository;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import es.prescripcionejercicio.entity.Ejercicio;

public interface EjercicioRepository extends JpaRepository<Ejercicio, Long> {

    /** Ejercicios que pueden seleccionarse al diseñar un entrenamiento. */
    List<Ejercicio> findByActivoTrue();

    /** Mejora 12: ejercicios con esos nombres (los de un entrenamiento publicado), los activos primero. */
    List<Ejercicio> findByNombreInOrderByActivoDescIdAsc(Collection<String> nombres);

    /** Catálogo completo (activos e inactivos) para la administración. */
    List<Ejercicio> findAllByOrderByTipoEjercicioNombreAscNombreAsc();

    /** Los entrenamientos guardan el nombre del ejercicio: no puede repetirse. */
    boolean existsByNombreIgnoreCase(String nombre);

    boolean existsByNombreIgnoreCaseAndIdNot(String nombre, Long id);
}

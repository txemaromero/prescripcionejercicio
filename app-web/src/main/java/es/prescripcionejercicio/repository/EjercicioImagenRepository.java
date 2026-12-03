package es.prescripcionejercicio.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import es.prescripcionejercicio.entity.EjercicioImagen;

public interface EjercicioImagenRepository extends JpaRepository<EjercicioImagen, Long> {
}

package es.prescripcionejercicio.service;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.entity.Ejercicio;
import es.prescripcionejercicio.entity.TipoEjercicio;
import es.prescripcionejercicio.model.ReglasFormularios.DatosEjercicio;
import es.prescripcionejercicio.model.ReglasFormularios.DatosTipoEjercicio;
import es.prescripcionejercicio.repository.EjercicioRepository;
import es.prescripcionejercicio.repository.TipoEjercicioRepository;

/**
 * Mejora 13.7: administración del catálogo de ejercicios. No se borra nada (los entrenamientos publicados
 * guardan el nombre de cada ejercicio): un ejercicio retirado se desactiva y deja de ofrecerse al diseñar.
 */
@Service
public class CatalogoService {

    /** Resultado de una operación: el mensaje de error o vacío si se ha guardado. */
    public record Resultado(Optional<String> error, String nombre) {

        static Resultado correcto(String nombre) {
            return new Resultado(Optional.empty(), nombre);
        }

        static Resultado fallo(String error) {
            return new Resultado(Optional.of(error), null);
        }
    }

    private final EjercicioRepository ejercicioRepository;
    private final TipoEjercicioRepository tipoEjercicioRepository;
    private final Validator validator;

    public CatalogoService(EjercicioRepository ejercicioRepository, TipoEjercicioRepository tipoEjercicioRepository,
                           Validator validator) {
        this.ejercicioRepository = ejercicioRepository;
        this.tipoEjercicioRepository = tipoEjercicioRepository;
        this.validator = validator;
    }

    @Transactional(readOnly = true)
    public List<TipoEjercicio> tipos() {
        return tipoEjercicioRepository.findAllByOrderByNombreAsc();
    }

    @Transactional(readOnly = true)
    public List<Ejercicio> ejercicios() {
        return ejercicioRepository.findAllByOrderByTipoEjercicioNombreAscNombreAsc();
    }

    /** Crea (id null) o modifica un ejercicio. */
    @Transactional
    public Resultado guardarEjercicio(Long id, DatosEjercicio datos) {
        DatosEjercicio limpios = new DatosEjercicio(recortar(datos.nombre()), recortar(datos.descripcion()),
                recortar(datos.nivel()), recortar(datos.material()), datos.tipoId(), datos.activo());
        Optional<String> errores = errores(limpios);
        if (errores.isPresent()) {
            return Resultado.fallo(errores.get());
        }
        Optional<TipoEjercicio> tipo = tipoEjercicioRepository.findById(limpios.tipoId());
        if (tipo.isEmpty()) {
            return Resultado.fallo("El tipo de ejercicio seleccionado no existe.");
        }
        boolean repetido = id == null
                ? ejercicioRepository.existsByNombreIgnoreCase(limpios.nombre())
                : ejercicioRepository.existsByNombreIgnoreCaseAndIdNot(limpios.nombre(), id);
        if (repetido) {
            return Resultado.fallo("Ya existe un ejercicio llamado «" + limpios.nombre() + "».");
        }
        Ejercicio ejercicio;
        if (id == null) {
            ejercicio = new Ejercicio();
        } else {
            Optional<Ejercicio> existente = ejercicioRepository.findById(id);
            if (existente.isEmpty()) {
                return Resultado.fallo("El ejercicio no existe.");
            }
            ejercicio = existente.get();
        }
        ejercicio.setNombre(limpios.nombre());
        ejercicio.setDescripcion(limpios.descripcion());
        ejercicio.setNivel(limpios.nivel());
        ejercicio.setMaterial(limpios.material());
        ejercicio.setTipoEjercicio(tipo.get());
        ejercicio.setActivo(limpios.activo());
        return Resultado.correcto(ejercicioRepository.save(ejercicio).getNombre());
    }

    /** Activa o desactiva un ejercicio; vacío si no existe. */
    @Transactional
    public Optional<String> cambiarActivo(Long id, boolean activo) {
        return ejercicioRepository.findById(id).map(ejercicio -> {
            ejercicio.setActivo(activo);
            return ejercicio.getNombre();
        });
    }

    /** Crea (id null) o modifica un tipo de ejercicio. */
    @Transactional
    public Resultado guardarTipo(Long id, DatosTipoEjercicio datos) {
        DatosTipoEjercicio limpios = new DatosTipoEjercicio(recortar(datos.nombre()), recortar(datos.descripcion()));
        Optional<String> errores = errores(limpios);
        if (errores.isPresent()) {
            return Resultado.fallo(errores.get());
        }
        boolean repetido = id == null
                ? tipoEjercicioRepository.existsByNombreIgnoreCase(limpios.nombre())
                : tipoEjercicioRepository.existsByNombreIgnoreCaseAndIdNot(limpios.nombre(), id);
        if (repetido) {
            return Resultado.fallo("Ya existe un tipo de ejercicio llamado «" + limpios.nombre() + "».");
        }
        TipoEjercicio tipo;
        if (id == null) {
            tipo = new TipoEjercicio();
        } else {
            Optional<TipoEjercicio> existente = tipoEjercicioRepository.findById(id);
            if (existente.isEmpty()) {
                return Resultado.fallo("El tipo de ejercicio no existe.");
            }
            tipo = existente.get();
        }
        tipo.setNombre(limpios.nombre());
        tipo.setDescripcion(limpios.descripcion());
        return Resultado.correcto(tipoEjercicioRepository.save(tipo).getNombre());
    }

    private Optional<String> errores(Object datos) {
        String mensajes = validator.validate(datos).stream()
                .map(ConstraintViolation::getMessage)
                .distinct()
                .sorted()
                .collect(Collectors.joining(" "));
        return mensajes.isEmpty() ? Optional.empty() : Optional.of(mensajes);
    }

    private static String recortar(String valor) {
        return valor == null || valor.isBlank() ? null : valor.strip();
    }
}

package es.prescripcionejercicio.config;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.entity.Ejercicio;
import es.prescripcionejercicio.entity.TipoEjercicio;
import es.prescripcionejercicio.repository.EjercicioRepository;
import es.prescripcionejercicio.repository.TipoEjercicioRepository;

/** Carga el catálogo de ejemplo (4 tipos y 8 ejercicios) si las tablas están vacías. */
@Component
public class DataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    private final TipoEjercicioRepository tipoEjercicioRepository;
    private final EjercicioRepository ejercicioRepository;

    public DataInitializer(TipoEjercicioRepository tipoEjercicioRepository, EjercicioRepository ejercicioRepository) {
        this.tipoEjercicioRepository = tipoEjercicioRepository;
        this.ejercicioRepository = ejercicioRepository;
    }

    @Override
    @Transactional
    public void run(String... args) {
        if (tipoEjercicioRepository.count() > 0 || ejercicioRepository.count() > 0) {
            log.info("Catálogo de ejercicios ya inicializado ({} ejercicios)", ejercicioRepository.count());
            return;
        }
        TipoEjercicio movilidad = tipoEjercicioRepository.save(
                new TipoEjercicio("Movilidad", "Ejercicios para mejorar el rango de movimiento articular."));
        TipoEjercicio fuerza = tipoEjercicioRepository.save(
                new TipoEjercicio("Fuerza", "Ejercicios para ganar fuerza y estabilidad muscular."));
        TipoEjercicio equilibrio = tipoEjercicioRepository.save(
                new TipoEjercicio("Equilibrio", "Ejercicios para mejorar el control postural y el equilibrio."));
        TipoEjercicio cardio = tipoEjercicioRepository.save(
                new TipoEjercicio("Cardio", "Ejercicios de resistencia cardiovascular de baja intensidad."));

        ejercicioRepository.saveAll(List.of(
                new Ejercicio("Movilidad de cadera", "Movimientos suaves de apertura y cierre de cadera.",
                        "Básico", "Sin material", movilidad),
                new Ejercicio("Rotaciones torácicas", "Rotaciones controladas del tronco para mejorar movilidad dorsal.",
                        "Básico", "Esterilla", movilidad),
                new Ejercicio("Sentadilla asistida", "Sentadilla parcial con apoyo para controlar la técnica.",
                        "Básico", "Silla o apoyo", fuerza),
                new Ejercicio("Puente de glúteo", "Elevación de pelvis en decúbito supino para activar glúteos.",
                        "Básico", "Esterilla", fuerza),
                new Ejercicio("Apoyo monopodal asistido", "Mantener apoyo sobre una pierna con soporte cercano.",
                        "Básico", "Pared o silla", equilibrio),
                new Ejercicio("Marcha en línea", "Caminar colocando un pie delante del otro para trabajar equilibrio.",
                        "Intermedio", "Sin material", equilibrio),
                new Ejercicio("Caminata suave", "Marcha continua a ritmo cómodo.",
                        "Básico", "Sin material", cardio),
                new Ejercicio("Bicicleta estática", "Trabajo cardiovascular controlado en bicicleta estática.",
                        "Básico", "Bicicleta estática", cardio)));
        log.info("Catálogo de ejercicios inicializado: 4 tipos y 8 ejercicios");
    }
}

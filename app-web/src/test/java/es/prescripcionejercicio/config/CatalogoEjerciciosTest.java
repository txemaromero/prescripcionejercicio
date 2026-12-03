package es.prescripcionejercicio.config;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import es.prescripcionejercicio.PruebaWebBase;
import es.prescripcionejercicio.entity.Ejercicio;
import es.prescripcionejercicio.entity.TipoEjercicio;
import es.prescripcionejercicio.repository.EjercicioRepository;
import es.prescripcionejercicio.repository.TipoEjercicioRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/** DataInitializer: catálogo de 4 tipos y 8 ejercicios activos; solo se listan los activos. */
class CatalogoEjerciciosTest extends PruebaWebBase {

    @Autowired
    private TipoEjercicioRepository tipoEjercicioRepository;

    @Autowired
    private EjercicioRepository ejercicioRepository;

    @Autowired
    private DataInitializer dataInitializer;

    @Test
    void alArrancar_existenCuatroTiposYOchoEjerciciosActivos() {
        assertThat(tipoEjercicioRepository.findAll()).extracting(TipoEjercicio::getNombre)
                .containsExactlyInAnyOrder("Movilidad", "Fuerza", "Equilibrio", "Cardio");
        assertThat(ejercicioRepository.findAll())
                .hasSize(8)
                .allMatch(Ejercicio::isActivo)
                .extracting(Ejercicio::getNombre, e -> e.getTipoEjercicio().getNombre(), Ejercicio::getNivel,
                        Ejercicio::getMaterial)
                .containsExactlyInAnyOrder(
                        tuple("Movilidad de cadera", "Movilidad", "Básico", "Sin material"),
                        tuple("Rotaciones torácicas", "Movilidad", "Básico", "Esterilla"),
                        tuple("Sentadilla asistida", "Fuerza", "Básico", "Silla o apoyo"),
                        tuple("Puente de glúteo", "Fuerza", "Básico", "Esterilla"),
                        tuple("Apoyo monopodal asistido", "Equilibrio", "Básico", "Pared o silla"),
                        tuple("Marcha en línea", "Equilibrio", "Intermedio", "Sin material"),
                        tuple("Caminata suave", "Cardio", "Básico", "Sin material"),
                        tuple("Bicicleta estática", "Cardio", "Básico", "Bicicleta estática"));
    }

    @Test
    void ejecutarDeNuevo_noDuplicaElCatalogo() {
        dataInitializer.run();

        assertThat(tipoEjercicioRepository.count()).isEqualTo(4);
        assertThat(ejercicioRepository.count()).isEqualTo(8);
    }

    @Test
    void findByActivoTrue_excluyeLosEjerciciosRetirados() {
        Ejercicio bicicleta = ejercicioRepository.findAll().stream()
                .filter(e -> e.getNombre().equals("Bicicleta estática")).findFirst().orElseThrow();
        bicicleta.setActivo(false);
        ejercicioRepository.save(bicicleta);
        try {
            List<Ejercicio> activos = ejercicioRepository.findByActivoTrue();
            assertThat(activos).hasSize(7).extracting(Ejercicio::getNombre).doesNotContain("Bicicleta estática");
        } finally {
            bicicleta.setActivo(true);
            ejercicioRepository.save(bicicleta);
        }
    }
}

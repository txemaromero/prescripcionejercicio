package es.prescripcionejercicio.resumenapi;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.resumenapi.entity.ResumenEntrenamiento;
import es.prescripcionejercicio.resumenapi.repository.ResumenEntrenamientoRepository;
import es.prescripcionejercicio.resumenapi.service.RetencionResumenesService;

/** Plazo de conservación: se borran los resúmenes creados hace más de resumen.retencion.dias (1825). */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class RetencionResumenesTest {

    @Autowired
    private ResumenEntrenamientoRepository repository;

    @Autowired
    private RetencionResumenesService retencion;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void borraSoloLosResumenesFueraDePlazo() {
        LocalDateTime ahora = LocalDateTime.now();
        Long antiguo = guardar(ahora.minusDays(1826)).getId();
        Long casiAlLimite = guardar(ahora.minusDays(1824)).getId();
        Long reciente = guardar(ahora.minusDays(3)).getId();

        assertThat(retencion.aplicar()).isEqualTo(1);

        // En la base de datos (el borrado masivo no pasa por la caché de JPA de esta transacción)
        assertThat(existe(antiguo)).isFalse();
        assertThat(existe(casiAlLimite)).isTrue();
        assertThat(existe(reciente)).isTrue();
        assertThat(retencion.aplicar()).isZero();
    }

    private boolean existe(Long id) {
        return jdbc.queryForObject("select count(*) from resumen_entrenamiento where id = ?", Integer.class, id) == 1;
    }

    private ResumenEntrenamiento guardar(LocalDateTime fechaCreacion) {
        ResumenEntrenamiento resumen = new ResumenEntrenamiento();
        resumen.setVersion(1);
        resumen.setProcessInstanceId(4100L);
        resumen.setNombrePaciente("Paciente");
        resumen.setApellidosPaciente("De Prueba");
        resumen.setEmailPaciente("paciente@example.com");
        resumen.setNombrePlan("Plan de prueba");
        resumen.setDuracionSemanas(4);
        resumen.setFrecuenciaSemanal(2);
        resumen.setTokenAcceso(UUID.randomUUID().toString());
        resumen.setFechaCreacion(fechaCreacion);
        return repository.saveAndFlush(resumen);
    }
}

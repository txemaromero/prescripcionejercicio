package es.prescripcionejercicio.resumenapi;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.resumenapi.entity.ResumenEntrenamiento;
import es.prescripcionejercicio.resumenapi.repository.ResumenEntrenamientoRepository;
import es.prescripcionejercicio.resumenapi.service.Cifrador;

/** Los datos del paciente y del plan se guardan cifrados y se leen descifrados. */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class CifradoPersistenciaTest {

    @Autowired
    private ResumenEntrenamientoRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Cifrador cifrador;

    @Autowired
    private EntityManager entityManager;

    @Test
    void enLaBaseDeDatosSoloHayDatosCifradosYLaHuellaDelEmail() {
        ResumenEntrenamiento resumen = new ResumenEntrenamiento();
        resumen.setVersion(1);
        resumen.setProcessInstanceId(91L);
        resumen.setNombrePaciente("Lucía");
        resumen.setApellidosPaciente("Martínez García");
        resumen.setEmailPaciente("lucia.martinez@example.com");
        resumen.setNombrePlan("Fortalecimiento lumbar");
        resumen.setDuracionSemanas(8);
        resumen.setFrecuenciaSemanal(3);
        resumen.setIndicacionesGenerales("Evitar cargas por encima del hombro");
        resumen.setObservacionesEntrenador("Progresar si no hay dolor");
        resumen.setEjerciciosSeleccionados("Puente de glúteo; Plancha");
        resumen.setTokenAcceso(UUID.randomUUID().toString());
        resumen.setFechaCreacion(LocalDateTime.now());
        Long id = repository.saveAndFlush(resumen).getId();

        // Lectura directa de las columnas (getString: en H2 las columnas text son CLOB)
        List<String> fila = jdbc.queryForObject("select nombre_paciente, apellidos_paciente, email_paciente, nombre_plan,"
                + " indicaciones_generales, observaciones_entrenador, ejercicios_seleccionados, email_hash"
                + " from resumen_entrenamiento where id = ?",
                (rs, n) -> List.of(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                        rs.getString(6), rs.getString(7), rs.getString(8)), id);
        assertThat(fila.subList(0, 7))
                .allSatisfy(valor -> assertThat(valor).startsWith(Cifrador.PREFIJO))
                .noneMatch(valor -> valor.contains("Lucía") || valor.contains("lumbar") || valor.contains("glúteo"));
        assertThat(fila.get(7)).isEqualTo(cifrador.huella("lucia.martinez@example.com"));

        entityManager.clear();   // que la lectura pase por la base de datos y el descifrado
        ResumenEntrenamiento leido = repository.findById(id).orElseThrow();
        assertThat(leido.getNombrePlan()).isEqualTo("Fortalecimiento lumbar");
        assertThat(leido.getEjerciciosSeleccionados()).isEqualTo("Puente de glúteo; Plancha");
        assertThat(leido.getEmailPaciente()).isEqualTo("lucia.martinez@example.com");
    }
}

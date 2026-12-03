package es.prescripcionejercicio.resumenapi.repository;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.dao.DataIntegrityViolationException;

import es.prescripcionejercicio.resumenapi.entity.ResumenEntrenamiento;
import es.prescripcionejercicio.resumenapi.service.Cifrador;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@ActiveProfiles("test")
@Import(Cifrador.class)   // el conversor de los datos cifrados lo necesita
class ResumenEntrenamientoRepositoryTest {

    @Autowired
    private ResumenEntrenamientoRepository repository;

    private static ResumenEntrenamiento resumen(String token) {
        ResumenEntrenamiento r = new ResumenEntrenamiento();
        r.setProcessInstanceId(42L);
        r.setNombrePaciente("Lucía");
        r.setApellidosPaciente("Martínez García");
        r.setEmailPaciente("paciente@example.com");
        r.setNombrePlan("Plan inicial de movilidad y fuerza lumbar");
        r.setDuracionSemanas(8);
        r.setFrecuenciaSemanal(3);
        // Texto largo (> 255 caracteres) para comprobar que las columnas no lo truncan
        r.setIndicacionesGenerales("Realizar los ejercicios de forma controlada. ".repeat(20));
        r.setEjerciciosSeleccionados("Movilidad de cadera\nPuente de glúteo\nCaminata suave");
        r.setTokenAcceso(token);
        r.setFechaCreacion(LocalDateTime.now());
        return r;
    }

    @Test
    void findByTokenAcceso_encuentraElResumenGuardado() {
        repository.saveAndFlush(resumen("token-1"));

        assertThat(repository.findByTokenAcceso("token-1"))
                .hasValueSatisfying(r -> {
                    assertThat(r.getNombrePlan()).isEqualTo("Plan inicial de movilidad y fuerza lumbar");
                    assertThat(r.getIndicacionesGenerales()).hasSizeGreaterThan(255);
                });
        assertThat(repository.findByTokenAcceso("otro")).isEmpty();
    }

    @Test
    void tokenAcceso_esUnico() {
        repository.saveAndFlush(resumen("token-duplicado"));

        assertThatThrownBy(() -> repository.saveAndFlush(resumen("token-duplicado")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}

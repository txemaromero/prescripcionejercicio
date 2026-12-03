package es.prescripcionejercicio.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.PruebaWebBase;
import es.prescripcionejercicio.entity.EmailEnvio;
import es.prescripcionejercicio.entity.EstadoEnvio;
import es.prescripcionejercicio.entity.EstadoRespuesta;
import es.prescripcionejercicio.repository.EmailEnvioRepository;

/** Los datos personales de las notificaciones se guardan cifrados y se leen descifrados. */
@Transactional
class CifradoPersistenciaTest extends PruebaWebBase {

    @Autowired
    private EmailEnvioRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Cifrador cifrador;

    @Autowired
    private EntityManager entityManager;

    @Test
    void enLaBaseDeDatosSoloHayDatosCifradosYLaHuellaDelEmail() {
        EmailEnvio envio = new EmailEnvio();
        envio.setProcessInstanceId(77L);
        envio.setNombrePaciente("Lucía");
        envio.setApellidosPaciente("Martínez García");
        envio.setEmailDestino("lucia.martinez@example.com");
        envio.setObservacionesCita("Traer el informe de la última analítica");
        envio.setEstadoEnvio(EstadoEnvio.PENDIENTE);
        envio.setEstadoRespuesta(EstadoRespuesta.PENDIENTE_RESPUESTA);
        envio.setTokenRespuesta(UUID.randomUUID().toString());
        envio.setFechaCreacion(LocalDateTime.now());
        Long id = repository.saveAndFlush(envio).getId();

        // Lectura directa de las columnas (getString: en H2 las columnas text son CLOB)
        List<String> fila = jdbc.queryForObject("select nombre_paciente, apellidos_paciente, email_destino,"
                + " observaciones_cita, email_hash from email_envio where id = ?",
                (rs, n) -> List.of(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5)), id);
        assertThat(fila.subList(0, 4))
                .allSatisfy(valor -> assertThat(valor).startsWith(Cifrador.PREFIJO))
                .noneMatch(valor -> valor.contains("Lucía") || valor.contains("example.com")
                        || valor.contains("analítica"));
        assertThat(fila.get(4)).isEqualTo(cifrador.huella("lucia.martinez@example.com"));

        entityManager.clear();   // que la lectura pase por la base de datos y el descifrado
        EmailEnvio leido = repository.findById(id).orElseThrow();
        assertThat(leido.getNombrePaciente()).isEqualTo("Lucía");
        assertThat(leido.getEmailDestino()).isEqualTo("lucia.martinez@example.com");
        assertThat(leido.getObservacionesCita()).isEqualTo("Traer el informe de la última analítica");
    }
}

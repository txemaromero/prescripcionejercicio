package es.prescripcionejercicio.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.kie.InstanciaProceso;
import es.prescripcionejercicio.kie.KieException;
import es.prescripcionejercicio.PruebaWebBase;
import es.prescripcionejercicio.entity.EmailEnvio;
import es.prescripcionejercicio.entity.EstadoEnvio;
import es.prescripcionejercicio.entity.EstadoRespuesta;
import es.prescripcionejercicio.entity.EventoAuditoria;
import es.prescripcionejercicio.repository.EmailEnvioRepository;
import es.prescripcionejercicio.repository.EventoAuditoriaRepository;

/**
 * Plazos de conservación: notificaciones sin actividad desde hace más de 365 días (solo de procesos terminados) y
 * eventos de auditoría de más de 730.
 */
@Transactional
class RetencionDatosTest extends PruebaWebBase {

    private static final long COMPLETADO = 9101L;
    private static final long EN_CURSO = 9102L;
    private static final long DESCONOCIDO = 9103L;
    private static final long CON_RESPUESTA_RECIENTE = 9104L;
    private static final long ABORTADO = 9105L;

    @Autowired
    private RetencionDatosService retencion;

    @Autowired
    private EmailEnvioRepository notificaciones;

    @Autowired
    private EventoAuditoriaRepository eventos;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AdherenciaService adherencia;

    @Test
    void borraLasNotificacionesAntiguasDeProcesosTerminadosYLaAuditoriaFueraDePlazo() {
        LocalDateTime ahora = LocalDateTime.now();
        Long completadaAntigua = notificacion(COMPLETADO, ahora.minusDays(400), null);
        Long completadaReciente = notificacion(COMPLETADO, ahora.minusDays(10), null);
        Long enCurso = notificacion(EN_CURSO, ahora.minusDays(500), ahora.minusDays(480));
        Long desconocida = notificacion(DESCONOCIDO, ahora.minusDays(366), null);
        Long respuestaReciente = notificacion(CON_RESPUESTA_RECIENTE, ahora.minusDays(400), ahora.minusDays(30));
        Long abortada = notificacion(ABORTADO, ahora.minusDays(700), ahora.minusDays(690));
        when(clienteKie.instancia(COMPLETADO)).thenReturn(proceso(COMPLETADO, 2));
        when(clienteKie.instancia(EN_CURSO)).thenReturn(proceso(EN_CURSO, 1));
        when(clienteKie.instancia(ABORTADO)).thenReturn(proceso(ABORTADO, 3));
        when(clienteKie.instancia(DESCONOCIDO)).thenThrow(new KieException("Could not find process instance with id " + DESCONOCIDO, 404));
        Long eventoAntiguo = evento(ahora.minusDays(731));
        Long eventoReciente = evento(ahora.minusDays(729));

        RetencionDatosService.Resultado resultado = retencion.aplicar();

        assertThat(resultado.notificaciones()).isEqualTo(3);
        assertThat(resultado.instanciasEnCurso()).isEqualTo(1);
        assertThat(resultado.instanciasSinComprobar()).isZero();
        assertThat(resultado.eventosAuditoria()).isEqualTo(1);
        assertThat(existe("email_envio", completadaAntigua)).isFalse();
        assertThat(existe("email_envio", desconocida)).isFalse();
        assertThat(existe("email_envio", abortada)).isFalse();
        assertThat(existe("email_envio", completadaReciente)).isTrue();
        assertThat(existe("email_envio", enCurso)).isTrue();
        assertThat(existe("email_envio", respuestaReciente)).isTrue();
        verify(clienteKie, never()).instancia(CON_RESPUESTA_RECIENTE);
        assertThat(existe("evento_auditoria", eventoAntiguo)).isFalse();
        assertThat(existe("evento_auditoria", eventoReciente)).isTrue();
        assertThat(eventos.findByAccionOrderByIdDesc(RetencionDatosService.ACCION)).first()
                .satisfies(e -> assertThat(e.getDetalle()).contains("Notificaciones borradas: 3")
                        .contains("procesos en curso conservados: 1").contains("eventos de auditoría borrados: 1"));
    }

    @Test
    void unErrorDeKieServerEnUnProcesoNoImpideBorrarLosDemas() {
        LocalDateTime ahora = LocalDateTime.now();
        Long conError = notificacion(EN_CURSO, ahora.minusDays(400), null);
        Long completada = notificacion(COMPLETADO, ahora.minusDays(400), null);
        when(clienteKie.instancia(EN_CURSO)).thenThrow(new KieException("Unexpected error", 500));
        when(clienteKie.instancia(COMPLETADO)).thenReturn(proceso(COMPLETADO, 2));

        RetencionDatosService.Resultado resultado = retencion.aplicar();

        assertThat(resultado.notificaciones()).isEqualTo(1);
        assertThat(resultado.instanciasSinComprobar()).isEqualTo(1);
        assertThat(existe("email_envio", conError)).isTrue();
        assertThat(existe("email_envio", completada)).isFalse();
    }

    @Test
    void lasSesionesAntiguasDeProcesosTerminadosTambienSeBorran() {
        java.time.LocalDate hoy = java.time.LocalDate.now();
        adherencia.registrar(COMPLETADO, 1, hoy.minusDays(500), hoy.minusDays(450), 3, 5, null);
        adherencia.registrar(EN_CURSO, 1, hoy.minusDays(500), hoy.minusDays(450), 3, 5, null);
        jdbc.update("update sesion_entrenamiento set fecha_registro = ? where process_instance_id in (?, ?)",
                LocalDateTime.now().minusDays(450), COMPLETADO, EN_CURSO);
        when(clienteKie.instancia(COMPLETADO)).thenReturn(proceso(COMPLETADO, 2));
        when(clienteKie.instancia(EN_CURSO)).thenReturn(proceso(EN_CURSO, 1));

        RetencionDatosService.Resultado resultado = retencion.aplicar();

        assertThat(resultado.sesiones()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from sesion_entrenamiento where process_instance_id = ?",
                Integer.class, COMPLETADO)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from sesion_entrenamiento where process_instance_id = ?",
                Integer.class, EN_CURSO)).isEqualTo(1);
    }

    @Test
    void sinKieServerConservaLasNotificacionesPeroAplicaElPlazoDeLaAuditoria() {
        LocalDateTime ahora = LocalDateTime.now();
        Long antigua = notificacion(COMPLETADO, ahora.minusDays(400), null);
        when(clienteKie.instancia(anyLong()))
                .thenThrow(new KieException("Connection refused"));
        Long eventoAntiguo = evento(ahora.minusDays(800));

        RetencionDatosService.Resultado resultado = retencion.aplicar();

        assertThat(resultado.notificaciones()).isZero();
        assertThat(resultado.instanciasSinComprobar()).isEqualTo(1);
        assertThat(existe("email_envio", antigua)).isTrue();
        assertThat(existe("evento_auditoria", eventoAntiguo)).isFalse();
    }

    private Long notificacion(long processInstanceId, LocalDateTime creada, LocalDateTime respondida) {
        EmailEnvio envio = new EmailEnvio();
        envio.setProcessInstanceId(processInstanceId);
        envio.setNombrePaciente("Paciente");
        envio.setApellidosPaciente("De Prueba");
        envio.setEmailDestino("paciente@example.com");
        envio.setEstadoEnvio(EstadoEnvio.ENVIADO);
        envio.setEstadoRespuesta(respondida == null ? EstadoRespuesta.PENDIENTE_RESPUESTA : EstadoRespuesta.CONFIRMADO);
        envio.setTokenRespuesta(UUID.randomUUID().toString());
        envio.setFechaCreacion(creada);
        envio.setFechaEnvio(creada.plusMinutes(1));
        envio.setFechaRespuesta(respondida);
        return notificaciones.saveAndFlush(envio).getId();
    }

    private Long evento(LocalDateTime fecha) {
        Long id = eventos.saveAndFlush(new EventoAuditoria("medico", "LOGIN", "Inicio de sesión", null)).getId();
        jdbc.update("update evento_auditoria set fecha = ? where id = ?", fecha, id);
        return id;
    }

    private boolean existe(String tabla, Long id) {
        return jdbc.queryForObject("select count(*) from " + tabla + " where id = ?", Integer.class, id) == 1;
    }

    private static InstanciaProceso proceso(long id, int estado) {
        return new InstanciaProceso(id, estado);
    }
}

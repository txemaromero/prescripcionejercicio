package es.prescripcionejercicio.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.PruebaWebBase;
import es.prescripcionejercicio.kie.InstanciaProceso;
import es.prescripcionejercicio.kie.KieException;
import es.prescripcionejercicio.kie.ResumenTarea;
import es.prescripcionejercicio.entity.EmailEnvio;
import es.prescripcionejercicio.entity.EstadoEnvio;
import es.prescripcionejercicio.entity.EstadoRespuesta;
import es.prescripcionejercicio.repository.EmailEnvioRepository;
import es.prescripcionejercicio.service.IndicadoresPrueba;

/** Mejora 14: panel de indicadores del proceso (KIE Server y base de datos de app-web). */
@Transactional
class IndicadoresTest extends PruebaWebBase {

    @Autowired
    private EmailEnvioRepository notificaciones;

    private static ResumenTarea tarea(long id, String nombre, int dias) {
        return new ResumenTarea(id, nombre, "Ready", 0L, LocalDateTime.now().minusDays(dias), null);
    }

    private void cita(EstadoRespuesta respuesta, boolean sustituida, int recordatorios) {
        EmailEnvio envio = new EmailEnvio();
        envio.setProcessInstanceId(9901L);
        envio.setNombrePaciente("Paciente");
        envio.setApellidosPaciente("Indicadores");
        envio.setEmailDestino("indicadores@example.com");
        envio.setEstadoEnvio(EstadoEnvio.ENVIADO);
        envio.setEstadoRespuesta(respuesta);
        envio.setTokenRespuesta(UUID.randomUUID().toString());
        envio.setFechaCreacion(LocalDateTime.now().minusDays(3));
        envio.setRevocado(sustituida);
        envio.setRecordatorios(recordatorios);
        notificaciones.saveAndFlush(envio);
    }

    @Test
    void lasDuracionesSeMuestranLegibles() {
        assertThat(IndicadoresPrueba.formatear(java.time.Duration.ofSeconds(45))).isEqualTo("45 s");
        assertThat(IndicadoresPrueba.formatear(java.time.Duration.ofMinutes(125))).isEqualTo("2 h 5 min");
        assertThat(IndicadoresPrueba.formatear(java.time.Duration.ofHours(76))).isEqualTo("3 d 4 h");
        assertThat(IndicadoresPrueba.formatear(java.time.Duration.ofDays(2))).isEqualTo("2 d");
    }

    @Test
    void elPanelReuneCasosTareasTiemposYCitas() throws Exception {
        when(clienteKie.instanciasPorEstado(List.of(1), 0, 1000))
                .thenReturn(List.of(new InstanciaProceso(1L, 1), new InstanciaProceso(2L, 1), new InstanciaProceso(3L, 1)));
        when(clienteKie.tareasPotenciales(eq("admin"), anyList(), eq(0), eq(1000)))
                .thenReturn(List.of(tarea(1, "Prescripción física", 8), tarea(2, "Prescripción física", 1),
                        tarea(3, "Seguimiento fisioterapéutico", 20)));
        when(clienteKie.consultar(anyString(), anyInt(), anyInt()))
                .thenReturn(List.of(List.of("Evaluación médica", 14.0, 7_500_000.0)));
        cita(EstadoRespuesta.PENDIENTE_RESPUESTA, false, 2);
        cita(EstadoRespuesta.CONFIRMADO, false, 0);
        cita(EstadoRespuesta.CANCELADA, false, 0);
        cita(EstadoRespuesta.PENDIENTE_RESPUESTA, true, 0);

        mockMvc.perform(get("/admin/indicadores").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(allOf(
                        containsString("<p class=\"indicador\">3</p>"),
                        // Prescripción: 2 pendientes, la más antigua de 8 días, 1 vencida (más de 5 días)
                        containsString("<td>Prescripción física</td>"),
                        containsString("<td>8 días</td>"),
                        containsString("<td class=\"alerta\">1</td>"),
                        // Los seguimientos no vencen
                        containsString("<td>Seguimiento fisioterapéutico</td>"),
                        containsString("<td>Evaluación médica</td>"),
                        containsString("<td>2 h 5 min</td>"),
                        containsString("Canceladas por el paciente"),
                        containsString("Propuestas sustituidas por otra"))));
    }

    @Test
    void sinKieServerElPanelSigueMostrandoLasCitas() throws Exception {
        when(clienteKie.instanciasPorEstado(anyList(), anyInt(), anyInt()))
                .thenThrow(new KieException("KIE Server no disponible"));
        when(clienteKie.tareasPotenciales(anyString(), anyList(), anyInt(), anyInt()))
                .thenThrow(new KieException("KIE Server no disponible"));
        // Falla el registro de la consulta o, si ya estaba registrada, la propia consulta
        doThrow(new KieException("KIE Server no disponible")).when(clienteKie).registrarConsulta(anyString(), anyString(), anyString());
        when(clienteKie.consultar(anyString(), anyInt(), anyInt()))
                .thenThrow(new KieException("KIE Server no disponible"));

        mockMvc.perform(get("/admin/indicadores").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(allOf(
                        containsString("KIE Server no está disponible."),
                        containsString("La consulta avanzada de KIE Server no está disponible."),
                        containsString("Pendientes de respuesta"),
                        not(containsString("<p class=\"indicador\">3</p>")))));
    }

    @Test
    void soloElAdministradorVeLosIndicadores() throws Exception {
        mockMvc.perform(get("/admin/indicadores").with(user("fisio1").roles("FISIO1")))
                .andExpect(status().isForbidden());
    }
}

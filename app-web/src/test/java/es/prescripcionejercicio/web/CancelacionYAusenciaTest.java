package es.prescripcionejercicio.web;

import static es.prescripcionejercicio.DatosPrueba.instancia;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;

import es.prescripcionejercicio.kie.KieException;
import es.prescripcionejercicio.DatosPrueba;
import es.prescripcionejercicio.PruebaWebBase;
import es.prescripcionejercicio.ReprogramacionCita;
import es.prescripcionejercicio.entity.EmailEnvio;
import es.prescripcionejercicio.entity.EstadoRespuesta;
import es.prescripcionejercicio.repository.EmailEnvioRepository;
import es.prescripcionejercicio.repository.EventoAuditoriaRepository;
import es.prescripcionejercicio.service.EmailEnvioService;
import es.prescripcionejercicio.service.ReprogramacionService;

/**
 * Mejora 10: cancelación de la cita por el paciente, ausencia registrada por fisio1 y cierre del caso desde
 * «Reprogramar cita».
 */
class CancelacionYAusenciaTest extends PruebaWebBase {

    private static final String SENAL = ReprogramacionService.SENAL_NUEVA_CITA;

    @Autowired
    private EmailEnvioService emailEnvioService;

    @Autowired
    private EmailEnvioRepository emailEnvioRepository;

    @Autowired
    private ReprogramacionService reprogramacionService;

    @Autowired
    private EventoAuditoriaRepository auditoria;

    private EmailEnvio notificar(long processInstanceId) {
        when(emailKafkaProducer.publicar(any())).thenReturn(CompletableFuture.completedFuture(null));
        return emailEnvioService.registrarYPublicar(processInstanceId, DatosPrueba.evaluacionMedica(true));
    }

    private EmailEnvio confirmada(long processInstanceId) throws Exception {
        EmailEnvio envio = notificar(processInstanceId);
        mockMvc.perform(get("/respuesta/confirmar").param("token", envio.getTokenRespuesta())).andExpect(status().isOk());
        return recargar(envio);
    }

    private EmailEnvio recargar(EmailEnvio envio) {
        return emailEnvioRepository.findById(envio.getId()).orElseThrow();
    }

    private void tarea(long id, String taskName, String nombre, long processInstanceId) {
        when(clienteKie.tarea(id))
                .thenReturn(instancia(id, taskName, nombre, "InProgress", processInstanceId, "fisio1"));
        when(clienteKie.variables(processInstanceId))
                .thenReturn(Map.of("evaluacionMedica", DatosPrueba.evaluacionMedica(true)));
    }

    @Test
    void elPacienteCancela_abreLaReprogramacionUnaSolaVez() throws Exception {
        EmailEnvio envio = notificar(902L);

        mockMvc.perform(get("/respuesta/cancelar").param("token", envio.getTokenRespuesta()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Cita cancelada")));
        mockMvc.perform(get("/respuesta/cancelar").param("token", envio.getTokenRespuesta()))
                .andExpect(status().isOk());

        assertThat(recargar(envio).getEstadoRespuesta()).isEqualTo(EstadoRespuesta.CANCELADA);
        verify(clienteKie, times(1)).enviarSenal(902L, SENAL);
        assertThat(emailEnvioService.pacienteHaConfirmado(902L)).isFalse();
    }

    @Test
    void trasConfirmar_noSePuedeCancelarConElMismoEnlace() throws Exception {
        EmailEnvio envio = confirmada(903L);

        mockMvc.perform(get("/respuesta/cancelar").param("token", envio.getTokenRespuesta()))
                .andExpect(status().isConflict());
        verify(clienteKie, never()).enviarSenal(anyLong(), anyString());
    }

    @Test
    void fisio1RegistraLaAusencia_laEvaluacionVuelveAEsperarYSeAbreLaReprogramacion() throws Exception {
        EmailEnvio envio = confirmada(904L);
        tarea(41L, "EvaluacionFisica", "Evaluación física", 904L);

        mockMvc.perform(get("/fisio1/tasks/41").with(user("fisio1").roles("FISIO1")))
                .andExpect(content().string(allOf(containsString("¿El paciente no acudió?"),
                        containsString("/fisio1/tasks/41/no-acudio"))));
        mockMvc.perform(post("/fisio1/tasks/41/no-acudio").with(csrf()).with(user("fisio1").roles("FISIO1")))
                .andExpect(redirectedUrl("/tasks"))
                .andExpect(flash().attribute("mensaje", containsString("Ausencia registrada")));

        assertThat(recargar(envio).getEstadoRespuesta()).isEqualTo(EstadoRespuesta.NO_ACUDIO);
        assertThat(emailEnvioService.pacienteHaConfirmado(904L)).isFalse();
        verify(clienteKie).enviarSenal(904L, SENAL);
        assertThat(auditoria.findByAccionOrderByIdDesc("AUSENCIA_REGISTRADA")).first()
                .satisfies(e -> {
                    assertThat(e.getUsuario()).isEqualTo("fisio1");
                    assertThat(e.getProcessInstanceId()).isEqualTo(904L);
                });
    }

    @Test
    void sinCitaConfirmada_noSeRegistraLaAusencia() throws Exception {
        notificar(905L);
        tarea(42L, "EvaluacionFisica", "Evaluación física", 905L);

        mockMvc.perform(post("/fisio1/tasks/42/no-acudio").with(csrf()).with(user("fisio1").roles("FISIO1")))
                .andExpect(redirectedUrl("/tasks"))
                .andExpect(flash().attribute("error", containsString("cita confirmada")));
        verify(clienteKie, never()).enviarSenal(anyLong(), anyString());
    }

    @Test
    void laAusenciaSoloSeRegistraEnLaEvaluacionFisicaYNoLaRegistraElMedico() throws Exception {
        confirmada(906L);
        tarea(43L, "PrescripcionFisica", "Prescripción física", 906L);

        mockMvc.perform(post("/fisio1/tasks/43/no-acudio").with(csrf()).with(user("fisio1").roles("FISIO1")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/medico/tasks/43/no-acudio").with(csrf()).with(user("medico").roles("MEDICO")))
                .andExpect(status().isForbidden());
    }

    @Test
    void unaAusenciaConElEnlaceCaducadoTambienSeReintenta() throws Exception {
        EmailEnvio envio = confirmada(907L);
        envio.setFechaExpiracion(LocalDateTime.now().minusDays(1));
        emailEnvioRepository.save(envio);
        doThrow(new KieException("KIE Server no disponible")).doNothing()
                .when(clienteKie).enviarSenal(907L, SENAL);
        emailEnvioService.registrarAusencia(907L).ifPresent(reprogramacionService::solicitar);
        assertThat(recargar(envio).getFechaSenal()).isNull();

        reprogramacionService.reintentarPendientes();

        assertThat(recargar(envio).getFechaSenal()).isNotNull();
    }

    @Test
    void laReprogramacionMuestraElMotivoYPermiteCerrarElCaso() throws Exception {
        EmailEnvio envio = notificar(908L);
        mockMvc.perform(get("/respuesta/cancelar").param("token", envio.getTokenRespuesta()));
        tarea(44L, "ReprogramarCita", "Reprogramar cita", 908L);

        mockMvc.perform(get("/fisio1/tasks/44").with(user("fisio1").roles("FISIO1")))
                .andExpect(content().string(allOf(containsString("El paciente ha cancelado la cita"),
                        containsString("Cerrar el caso"), containsString("Enviar nueva propuesta"))));

        mockMvc.perform(post("/fisio1/tasks/44/reprogramar-cita").with(csrf()).with(user("fisio1").roles("FISIO1"))
                        .param("cerrarCaso", "true")
                        .param("motivoCierre", "  No desea continuar con el tratamiento  "))
                .andExpect(redirectedUrl("/tasks"))
                .andExpect(flash().attribute("mensaje", containsString("Caso cerrado")));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> salida = ArgumentCaptor.forClass(Map.class);
        verify(clienteKie).completar(eq(44L), eq("fisio1"), salida.capture());
        ReprogramacionCita cierre = (ReprogramacionCita) salida.getValue().get("reprogramacionCita");
        assertThat(cierre.getCerrarCaso()).isTrue();
        assertThat(cierre.getMotivoCierre()).isEqualTo("No desea continuar con el tratamiento");
        assertThat(cierre.getFechaCita()).isNull();
        assertThat(recargar(envio).isRevocado()).isTrue();
        assertThat(auditoria.findByAccionOrderByIdDesc("CASO_CERRADO")).first()
                .satisfies(e -> assertThat(e.getProcessInstanceId()).isEqualTo(908L));
    }

    @Test
    void cerrarElCasoExigeUnMotivo() throws Exception {
        notificar(909L);
        tarea(45L, "ReprogramarCita", "Reprogramar cita", 909L);

        mockMvc.perform(post("/fisio1/tasks/45/reprogramar-cita").with(csrf()).with(user("fisio1").roles("FISIO1"))
                        .param("cerrarCaso", "true").param("motivoCierre", "  "))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Indica el motivo del cierre del caso.")));
        verify(clienteKie, never()).completar(anyLong(), anyString(), anyMap());
    }
}

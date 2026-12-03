package es.prescripcionejercicio.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.kie.InstanciaProceso;
import es.prescripcionejercicio.kie.KieException;
import es.prescripcionejercicio.kie.Tarea;
import es.prescripcionejercicio.PruebaWebBase;
import es.prescripcionejercicio.client.ResumenApiClient;
import es.prescripcionejercicio.client.ResumenApiException;
import es.prescripcionejercicio.entity.EmailEnvio;
import es.prescripcionejercicio.entity.EstadoEnvio;
import es.prescripcionejercicio.entity.EstadoRespuesta;
import es.prescripcionejercicio.model.ResumenTitular;
import es.prescripcionejercicio.repository.EmailEnvioRepository;
import es.prescripcionejercicio.repository.EventoAuditoriaRepository;
import es.prescripcionejercicio.service.AuditoriaService;

/** Derechos de los pacientes (RGPD): consulta, exportación y supresión de sus datos de contacto, solo para ADMIN. */
@Transactional
class PrivacidadTest extends PruebaWebBase {

    private static final String EMAIL = "ana.titular@example.com";

    @MockitoBean
    private ResumenApiClient resumenApiClient;

    @Autowired
    private EmailEnvioRepository notificaciones;

    @Autowired
    private EventoAuditoriaRepository auditoria;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AuditoriaService auditoriaService;

    @Autowired
    private es.prescripcionejercicio.service.AdherenciaService adherencia;

    @Test
    void soloElAdministradorPuedeUsarLaPagina() throws Exception {
        mockMvc.perform(get("/admin/privacidad").with(user("medico").roles("MEDICO"))).andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/privacidad/consulta").param("email", EMAIL).with(csrf())
                .with(user("fisio1").roles("FISIO1"))).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/privacidad").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
    }

    @Test
    void laConsultaMuestraSusNotificacionesResumenesYProcesos() throws Exception {
        notificacion(7001L, EMAIL, "Ana");
        notificacion(7002L, EMAIL, "Ana");
        notificacion(7003L, "otra.persona@example.com", "Berta");
        when(resumenApiClient.consultarTitular(EMAIL)).thenReturn(List.of(resumen(7002L, "Plan de fuerza")));
        estado(7001L, 2);
        estado(7002L, 1);

        // Sin distinguir mayúsculas ni espacios
        mockMvc.perform(como("admin", post("/admin/privacidad/consulta").param("email", "  Ana.Titular@example.com ")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Plan de fuerza")))
                .andExpect(content().string(containsString("Proceso 7001")))
                .andExpect(content().string(containsString("Completado")))
                .andExpect(content().string(containsString("En curso")))
                .andExpect(content().string(containsString("no se pueden suprimir hasta que terminen")))
                .andExpect(content().string(not(containsString("Berta"))))
                .andExpect(content().string(not(containsString("Suprimir sus datos de contacto"))));

        assertThat(auditoria.findByAccionOrderByIdDesc("CONSULTA_DATOS_PACIENTE")).first()
                .satisfies(e -> assertThat(e.getDetalle()).contains("2 notificaciones, 1 resúmenes, 2 procesos")
                        .doesNotContain("ana.titular"));
    }

    @Test
    void laExportacionEsUnJsonConSusDatosSinLosTokensDeLosEnlaces() throws Exception {
        EmailEnvio envio = notificacion(7101L, EMAIL, "Ana");
        when(resumenApiClient.consultarTitular(EMAIL)).thenReturn(List.of(resumen(7101L, "Plan de movilidad")));
        estado(7101L, 2);

        mockMvc.perform(como("admin", post("/admin/privacidad/exportacion").param("email", EMAIL)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("attachment")))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.notificaciones[0].email").value(EMAIL))
                .andExpect(jsonPath("$.notificaciones[0].nombre").value("Ana"))
                .andExpect(jsonPath("$.resumenes[0].nombrePlan").value("Plan de movilidad"))
                .andExpect(jsonPath("$.procesos[0].id").value(7101))
                .andExpect(jsonPath("$.procesos[0].estado").value("Completado"))
                .andExpect(jsonPath("$.datosClinicos").exists())
                .andExpect(content().string(not(containsString(envio.getTokenRespuesta()))));

        assertThat(auditoria.findByAccionOrderByIdDesc("EXPORTACION_DATOS_PACIENTE")).isNotEmpty();
    }

    @Test
    void losAccesosASusProcesosAparecenEnLaConsultaYEnLaExportacion() throws Exception {
        notificacion(7501L, EMAIL, "Ana");
        when(resumenApiClient.consultarTitular(EMAIL)).thenReturn(List.of());
        estado(7501L, 2);
        auditoriaService.registrar("fisio1", "TAREA_ABIERTA", "Tarea 40 (EvaluacionFisica) de la instancia 7501", 7501L);
        auditoriaService.registrar(AuditoriaService.PACIENTE, "RESUMEN_CONSULTADO", "Resultado: DISPONIBLE", 7501L);
        auditoriaService.registrar("fisio2", "TAREA_ABIERTA", "Tarea 41 de la instancia 7599", 7599L);

        mockMvc.perform(como("admin", post("/admin/privacidad/consulta").param("email", EMAIL)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Accesos a sus datos (<span>2</span>)")))
                .andExpect(content().string(containsString("Tarea 40 (EvaluacionFisica)")))
                .andExpect(content().string(not(containsString("Tarea 41"))));

        mockMvc.perform(como("admin", post("/admin/privacidad/exportacion").param("email", EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accesos.length()").value(2))
                .andExpect(jsonPath("$.accesos[0].accion").value("RESUMEN_CONSULTADO"))
                .andExpect(jsonPath("$.accesos[0].usuario").value(AuditoriaService.PACIENTE))
                .andExpect(jsonPath("$.accesos[1].usuario").value("fisio1"));
    }

    @Test
    void lasSesionesRegistradasVanEnLaDescargaYSeBorranConLaSupresion() throws Exception {
        notificacion(7601L, EMAIL, "Ana");
        when(resumenApiClient.consultarTitular(EMAIL)).thenReturn(List.of());
        estado(7601L, 2);
        java.time.LocalDate hoy = java.time.LocalDate.now();
        adherencia.registrar(7601L, 1, hoy.minusDays(10), hoy.minusDays(2), 3, 6, "Algo cansada");

        mockMvc.perform(como("admin", post("/admin/privacidad/exportacion").param("email", EMAIL)))
                .andExpect(jsonPath("$.sesiones[0].dolor").value(3))
                .andExpect(jsonPath("$.sesiones[0].comentario").value("Algo cansada"));
        mockMvc.perform(como("admin", post("/admin/privacidad/supresion").param("email", EMAIL)
                        .param("confirmacion", "true")))
                .andExpect(flash().attribute("mensaje", containsString("También sus 1 sesiones registradas")));

        assertThat(jdbc.queryForObject("select count(*) from sesion_entrenamiento where process_instance_id = 7601",
                Integer.class)).isZero();
    }

    @Test
    void sinElServicioDeResumenesNoSeHaceUnaExportacionIncompleta() throws Exception {
        notificacion(7151L, EMAIL, "Ana");
        when(resumenApiClient.consultarTitular(EMAIL)).thenThrow(new ResumenApiException("caído"));

        mockMvc.perform(como("admin", post("/admin/privacidad/exportacion").param("email", EMAIL)))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/privacidad"))
                .andExpect(flash().attribute("error", containsString("no responde")));
    }

    @Test
    void conProcesosEnCursoLaSupresionSeRechazaYNoSeBorraNada() throws Exception {
        EmailEnvio envio = notificacion(7201L, EMAIL, "Ana");
        when(resumenApiClient.consultarTitular(EMAIL)).thenReturn(List.of());
        estado(7201L, 1);

        mockMvc.perform(como("admin", post("/admin/privacidad/supresion").param("email", EMAIL)
                        .param("confirmacion", "true")))
                .andExpect(redirectedUrl("/admin/privacidad"))
                .andExpect(flash().attribute("error", containsString("procesos en curso (7201)")));

        assertThat(existe(envio.getId())).isTrue();
        verify(resumenApiClient, never()).suprimirTitular(anyString());
        assertThat(auditoria.findByAccionOrderByIdDesc("SUPRESION_DATOS_RECHAZADA")).isNotEmpty();
    }

    @Test
    void laSupresionBorraSusNotificacionesYResumenesSiSusProcesosTerminaron() throws Exception {
        EmailEnvio primera = notificacion(7301L, EMAIL, "Ana");
        EmailEnvio segunda = notificacion(7302L, EMAIL, "Ana");
        EmailEnvio ajena = notificacion(7303L, "otra.persona@example.com", "Berta");
        when(resumenApiClient.consultarTitular(EMAIL)).thenReturn(List.of(resumen(7301L, "Plan de fuerza")));
        when(resumenApiClient.suprimirTitular(EMAIL)).thenReturn(1);
        estado(7301L, 3);
        when(clienteKie.instancia(7302L)).thenThrow(
                new KieException("Could not find process instance with id 7302", 404));

        mockMvc.perform(como("admin", post("/admin/privacidad/supresion").param("email", EMAIL)
                        .param("confirmacion", "true")))
                .andExpect(redirectedUrl("/admin/privacidad"))
                .andExpect(flash().attribute("mensaje", containsString("2 notificaciones y 1 resúmenes")));

        assertThat(existe(primera.getId())).isFalse();
        assertThat(existe(segunda.getId())).isFalse();
        assertThat(existe(ajena.getId())).isTrue();
        assertThat(auditoria.findByAccionOrderByIdDesc("SUPRESION_DATOS_PACIENTE")).first()
                .satisfies(e -> assertThat(e.getDetalle()).contains("2 notificaciones, 1 resúmenes")
                        .doesNotContain("ana.titular"));
    }

    @Test
    void sinConfirmacionLaSupresionNoBorraNada() throws Exception {
        EmailEnvio envio = notificacion(7401L, EMAIL, "Ana");

        mockMvc.perform(como("admin", post("/admin/privacidad/supresion").param("email", EMAIL)))
                .andExpect(redirectedUrl("/admin/privacidad"))
                .andExpect(flash().attribute("error", containsString("confirmación")));

        assertThat(existe(envio.getId())).isTrue();
        verify(resumenApiClient, never()).suprimirTitular(anyString());
    }

    private MockHttpServletRequestBuilder como(String usuario, MockHttpServletRequestBuilder peticion) {
        return peticion.with(csrf()).with(user(usuario).roles("ADMIN"));
    }

    private EmailEnvio notificacion(long processInstanceId, String email, String nombre) {
        EmailEnvio envio = new EmailEnvio();
        envio.setProcessInstanceId(processInstanceId);
        envio.setNombrePaciente(nombre);
        envio.setApellidosPaciente("Prueba");
        envio.setEmailDestino(email);
        envio.setEstadoEnvio(EstadoEnvio.ENVIADO);
        envio.setEstadoRespuesta(EstadoRespuesta.CONFIRMADO);
        envio.setTokenRespuesta(UUID.randomUUID().toString());
        envio.setFechaCreacion(LocalDateTime.now().minusDays(20));
        return notificaciones.saveAndFlush(envio);
    }

    private static ResumenTitular resumen(long processInstanceId, String plan) {
        return new ResumenTitular(1L, processInstanceId, 1, "Ana", "Prueba", EMAIL, plan, 8, 3, null, null,
                "Puente de glúteo", LocalDateTime.now().minusDays(10), LocalDateTime.now().plusDays(300), null);
    }

    private void estado(long processInstanceId, int estado) {
        when(clienteKie.instancia(processInstanceId))
                .thenReturn(new InstanciaProceso(processInstanceId, estado));
    }

    private boolean existe(Long id) {
        return jdbc.queryForObject("select count(*) from email_envio where id = ?", Integer.class, id) == 1;
    }
}

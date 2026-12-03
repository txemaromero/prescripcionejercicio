package es.prescripcionejercicio.web;

import static es.prescripcionejercicio.DatosPrueba.instancia;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.DatosPrueba;
import es.prescripcionejercicio.PruebaWebBase;
import es.prescripcionejercicio.client.ResumenApiClient;
import es.prescripcionejercicio.entity.EmailEnvio;
import es.prescripcionejercicio.entity.EstadoEnvio;
import es.prescripcionejercicio.entity.EstadoRespuesta;
import es.prescripcionejercicio.entity.TipoNotificacion;
import es.prescripcionejercicio.model.ResumenResponse;
import es.prescripcionejercicio.repository.EmailEnvioRepository;
import es.prescripcionejercicio.repository.SesionEntrenamientoRepository;
import es.prescripcionejercicio.service.AdherenciaPrueba;
import es.prescripcionejercicio.service.AdherenciaService;
import es.prescripcionejercicio.service.Cifrador;

/**
 * Mejora 13: el paciente registra sus sesiones desde el enlace del resumen y el fisioterapeuta ve la adherencia en el
 * seguimiento.
 */
@Transactional
class AdherenciaTest extends PruebaWebBase {

    @MockitoBean
    private ResumenApiClient resumenApiClient;

    @Autowired
    private SesionEntrenamientoRepository sesiones;

    @Autowired
    private EmailEnvioRepository notificaciones;

    @Autowired
    private AdherenciaService adherencia;

    @Autowired
    private JdbcTemplate jdbc;

    /** Resumen publicado hace 14 días: 3 sesiones por semana durante 8 semanas → 6 previstas hasta hoy. */
    private String resumenPublicado(long processInstanceId) {
        String token = UUID.randomUUID().toString();
        ResumenResponse resumen = new ResumenResponse();
        resumen.setProcessInstanceId(processInstanceId);
        resumen.setNombrePlan("Plan de prueba");
        resumen.setNombrePaciente("Lucía");
        resumen.setApellidosPaciente("Martínez García");
        resumen.setDuracionSemanas(8);
        resumen.setFrecuenciaSemanal(3);
        resumen.setEjerciciosSeleccionados("Caminata suave");
        resumen.setTokenAcceso(token);
        resumen.setVersion(1);
        resumen.setFechaCreacion(LocalDateTime.now().minusDays(14));
        when(resumenApiClient.consultarResumen(token))
                .thenReturn(new ResumenApiClient.Consulta(ResumenApiClient.Estado.DISPONIBLE, resumen));
        return token;
    }

    private org.springframework.test.web.servlet.ResultActions registrar(String token, LocalDate fecha, int dolor,
                                                                         int esfuerzo, String comentario) throws Exception {
        return mockMvc.perform(post("/entrenamiento/resumen/{token}/sesiones", token).with(csrf())
                .param("fecha", fecha.toString()).param("dolor", String.valueOf(dolor))
                .param("esfuerzo", String.valueOf(esfuerzo)).param("comentario", comentario));
    }

    @Test
    void lasSesionesPrevistasDependenDeLaFrecuenciaYNoPasanDeLaDuracion() {
        LocalDate inicio = LocalDate.of(2030, 1, 1);
        assertThat(AdherenciaPrueba.previstas(inicio, inicio, 3, 8)).isZero();
        assertThat(AdherenciaPrueba.previstas(inicio, inicio.plusDays(7), 3, 8)).isEqualTo(3);
        assertThat(AdherenciaPrueba.previstas(inicio, inicio.plusDays(10), 3, 8)).isEqualTo(4);
        assertThat(AdherenciaPrueba.previstas(inicio, inicio.plusDays(200), 3, 8)).isEqualTo(24);
        assertThat(AdherenciaPrueba.previstas(inicio, inicio.minusDays(1), 3, 8)).isZero();
        assertThat(AdherenciaPrueba.previstas(inicio, inicio.plusDays(7), null, 8)).isZero();
    }

    @Test
    void elPacienteRegistraUnaSesionSinLoginYVeSuProgreso() throws Exception {
        String token = resumenPublicado(9301L);

        registrar(token, LocalDate.now().minusDays(1), 3, 6, "Molestia leve al final")
                .andExpect(redirectedUrl("/entrenamiento/resumen/" + token + "#progreso"))
                .andExpect(flash().attribute("mensajeSesion", containsString("Sesión registrada")));

        mockMvc.perform(get("/entrenamiento/resumen/{token}", token))
                .andExpect(status().isOk())
                .andExpect(content().string(allOf(
                        containsString("Has registrado 1 sesión de las 6 previstas hasta hoy (17 %)"),
                        containsString("dolor 3/10, esfuerzo 6/10"),
                        containsString("Registrar sesión"))));
        // El comentario se guarda cifrado
        String guardado = jdbc.queryForObject(
                "select comentario from sesion_entrenamiento where process_instance_id = 9301", String.class);
        assertThat(guardado).startsWith(Cifrador.PREFIJO).doesNotContain("Molestia");
    }

    @Test
    void seRechazanLasFechasFuturasOAnterioresAlPlanLosValoresFueraDeRangoYLosDiasRepetidos() throws Exception {
        String token = resumenPublicado(9302L);

        registrar(token, LocalDate.now().plusDays(1), 3, 5, "")
                .andExpect(flash().attribute("errorSesion", containsString("fecha futura")));
        registrar(token, LocalDate.now().minusDays(30), 3, 5, "")
                .andExpect(flash().attribute("errorSesion", containsString("anterior a la publicación del plan")));
        registrar(token, LocalDate.now(), 11, 5, "")
                .andExpect(flash().attribute("errorSesion", containsString("dolor")));
        registrar(token, LocalDate.now(), 2, 0, "")
                .andExpect(flash().attribute("errorSesion", containsString("esfuerzo")));
        registrar(token, LocalDate.now(), 2, 4, "");
        registrar(token, LocalDate.now(), 1, 3, "")
                .andExpect(flash().attribute("errorSesion", containsString("Ya registraste una sesión")));

        assertThat(sesiones.findByProcessInstanceIdInOrderByFechaAsc(java.util.List.of(9302L))).hasSize(1);
    }

    @Test
    void conElEnlaceCaducadoNoSeRegistraNada() throws Exception {
        when(resumenApiClient.consultarResumen("caducado"))
                .thenReturn(new ResumenApiClient.Consulta(ResumenApiClient.Estado.NO_DISPONIBLE, null));

        mockMvc.perform(post("/entrenamiento/resumen/caducado/sesiones").with(csrf())
                        .param("fecha", LocalDate.now().toString()).param("dolor", "2").param("esfuerzo", "4"))
                .andExpect(redirectedUrl("/entrenamiento/resumen/caducado"));
        assertThat(sesiones.count()).isZero();
    }

    @Test
    void elFisioterapeutaVeLaAdherenciaEnElSeguimientoConElPorcentajeCalculado() throws Exception {
        long pid = 9303L;
        // Publicación del plan hace 14 días (correo del resumen) y dos sesiones registradas
        EmailEnvio publicacion = new EmailEnvio();
        publicacion.setTipo(TipoNotificacion.RESUMEN);
        publicacion.setProcessInstanceId(pid);
        publicacion.setNombrePaciente("Lucía");
        publicacion.setApellidosPaciente("Martínez García");
        publicacion.setEmailDestino("paciente@example.com");
        publicacion.setEstadoEnvio(EstadoEnvio.ENVIADO);
        publicacion.setEstadoRespuesta(EstadoRespuesta.PENDIENTE_RESPUESTA);
        publicacion.setTokenRespuesta(UUID.randomUUID().toString());
        publicacion.setTokenResumen(UUID.randomUUID().toString());
        publicacion.setFechaCreacion(LocalDateTime.now().minusDays(14));
        notificaciones.saveAndFlush(publicacion);
        LocalDate inicio = LocalDate.now().minusDays(14);
        adherencia.registrar(pid, 1, inicio, LocalDate.now().minusDays(10), 4, 6, "Bien");
        adherencia.registrar(pid, 1, inicio, LocalDate.now().minusDays(3), 2, 5, null);
        when(clienteKie.tarea(71L))
                .thenReturn(instancia(71, "SeguimientoFisio", "Seguimiento fisioterapéutico", "InProgress", pid, "fisio1"));
        when(clienteKie.variables(pid))
                .thenReturn(DatosPrueba.variablesHastaEntrenamiento());

        mockMvc.perform(get("/fisio1/tasks/71").with(user("fisio1").roles("FISIO1")))
                .andExpect(status().isOk())
                .andExpect(content().string(allOf(
                        containsString("Adherencia registrada por el paciente"),
                        containsString("2 de 6 previstas hasta hoy (33 %)"),
                        containsString("dolor 4/10, esfuerzo 6/10 · Bien"),
                        containsString("name=\"adherencia\" value=\"33\""))));
    }
}

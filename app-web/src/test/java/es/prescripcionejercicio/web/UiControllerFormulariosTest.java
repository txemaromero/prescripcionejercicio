package es.prescripcionejercicio.web;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;

import es.prescripcionejercicio.Entrenamiento;
import es.prescripcionejercicio.EvaluacionFisica;
import es.prescripcionejercicio.EvaluacionMedica;
import es.prescripcionejercicio.NivelActividad;
import es.prescripcionejercicio.NivelFisico;
import es.prescripcionejercicio.ObjetivoPrincipal;
import es.prescripcionejercicio.PrescripcionFisica;
import es.prescripcionejercicio.PruebaWebBase;
import es.prescripcionejercicio.SeguimientoFisio;
import es.prescripcionejercicio.SeguimientoMedico;
import es.prescripcionejercicio.entity.Ejercicio;
import es.prescripcionejercicio.entity.EmailEnvio;
import es.prescripcionejercicio.entity.EstadoEnvio;
import es.prescripcionejercicio.entity.EstadoRespuesta;
import es.prescripcionejercicio.entity.TipoEjercicio;
import es.prescripcionejercicio.repository.EjercicioRepository;
import es.prescripcionejercicio.repository.EmailEnvioRepository;
import es.prescripcionejercicio.repository.TipoEjercicioRepository;

import static es.prescripcionejercicio.DatosPrueba.instancia;
import static es.prescripcionejercicio.DatosPrueba.variablesHastaEntrenamiento;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Formularios de las 7 tareas: continuidad de datos y variables enviadas en cada completeTask. */
class UiControllerFormulariosTest extends PruebaWebBase {

    private static final long PID = 30L;

    @Autowired
    private EjercicioRepository ejercicioRepository;

    @Autowired
    private TipoEjercicioRepository tipoEjercicioRepository;

    @Autowired
    private EmailEnvioRepository emailEnvioRepository;

    private TipoEjercicio tipoPrueba;
    private Ejercicio activoA;
    private Ejercicio activoB;
    private Ejercicio inactivo;

    @BeforeEach
    void catalogoDePrueba() {
        tipoPrueba = tipoEjercicioRepository.save(new TipoEjercicio("Tipo de prueba", "Solo para pruebas"));
        activoA = ejercicioRepository.save(new Ejercicio("Ejercicio A de prueba", "Descripción A", "Básico", "Sin material", tipoPrueba));
        activoB = ejercicioRepository.save(new Ejercicio("Ejercicio B de prueba", "Descripción B", "Intermedio", "Esterilla", tipoPrueba));
        Ejercicio retirado = new Ejercicio("Ejercicio retirado de prueba", "No disponible", "Básico", "Sin material", tipoPrueba);
        retirado.setActivo(false);
        inactivo = ejercicioRepository.save(retirado);
        when(clienteKie.variables(PID)).thenReturn(variablesHastaEntrenamiento());
    }

    @AfterEach
    void limpiarDatos() {
        ejercicioRepository.deleteAll(List.of(activoA, activoB, inactivo));
        tipoEjercicioRepository.delete(tipoPrueba);
        emailEnvioRepository.findAll().stream()
                .filter(e -> e.getProcessInstanceId() == PID)
                .forEach(emailEnvioRepository::delete);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> variablesEnviadas(long tarea, String actor) {
        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(clienteKie).completar(eq(tarea), eq(actor), captor.capture());
        return captor.getValue();
    }

    // ------------------------------------------------------------------ continuidad de datos en los formularios

    /** Registra una notificación confirmada por el paciente para la instancia. */
    private void citaConfirmada(long processInstanceId) {
        EmailEnvio envio = new EmailEnvio();
        envio.setProcessInstanceId(processInstanceId);
        envio.setEmailDestino("paciente@example.com");
        envio.setEstadoEnvio(EstadoEnvio.ENVIADO);
        envio.setEstadoRespuesta(EstadoRespuesta.CONFIRMADO);
        envio.setTokenRespuesta(UUID.randomUUID().toString());
        envio.setFechaCreacion(LocalDateTime.now());
        emailEnvioRepository.save(envio);
    }

    @Test
    void evaluacionFisica_muestraLosDatosDelMedico() throws Exception {
        citaConfirmada(PID);
        when(clienteKie.tarea(11L))
                .thenReturn(instancia(11, "EvaluacionFisica", "Evaluación física", "Reserved", PID));

        mockMvc.perform(get("/fisio1/tasks/11").with(user("fisio1").roles("FISIO1")))
                .andExpect(status().isOk())
                .andExpect(view().name("evaluacion_fisica"))
                .andExpect(content().string(allOf(
                        containsString("Lucía"), containsString("Martínez García"),
                        containsString("Dolor lumbar recurrente"), containsString("120/80"),
                        containsString("Moderado"), containsString("Ganancia de fuerza"),
                        containsString("action=\"/fisio1/tasks/11/evaluacion-fisica\""),
                        containsString("Completar evaluación física"))));
    }

    @Test
    void prescripcion_muestraEvaluacionesYPartirDeLaVigente() throws Exception {
        when(clienteKie.tarea(12L))
                .thenReturn(instancia(12, "PrescripcionFisica", "Prescripción física", "InProgress", PID));

        mockMvc.perform(get("/fisio1/tasks/12").with(user("fisio1").roles("FISIO1")))
                .andExpect(status().isOk())
                .andExpect(view().name("prescripcion_fisica"))
                .andExpect(content().string(allOf(
                        containsString("Molestia al flexionar el tronco"),
                        containsString("Dolor lumbar recurrente"),
                        containsString("Guardar prescripción física"))))
                .andExpect(model().attribute("prescripcionFisica",
                        org.hamcrest.Matchers.hasProperty("duracionSemanas", org.hamcrest.Matchers.is(8))));
    }

    @Test
    void disenoEntrenamiento_muestraSoloEjerciciosActivos() throws Exception {
        when(clienteKie.tarea(13L))
                .thenReturn(instancia(13, "DisenoEntrenamiento", "Diseño de entrenamiento", "InProgress", PID));

        mockMvc.perform(get("/fisio2/tasks/13").with(user("fisio2").roles("FISIO2")))
                .andExpect(status().isOk())
                .andExpect(view().name("entrenamiento"))
                .andExpect(content().string(allOf(
                        containsString("Ejercicio A de prueba"),
                        containsString("Ejercicio B de prueba"),
                        not(containsString("Ejercicio retirado de prueba")),
                        containsString("Tipo de prueba"),
                        containsString("8 semanas"),
                        containsString("3 días por semana"),
                        containsString("Guardar entrenamiento"))));
    }

    @Test
    void subirEntrenamiento_muestraElPlanCompleto() throws Exception {
        when(clienteKie.tarea(14L))
                .thenReturn(instancia(14, "SubirEntrenamiento", "Subir entrenamiento", "InProgress", PID));

        mockMvc.perform(get("/fisio2/tasks/14").with(user("fisio2").roles("FISIO2")))
                .andExpect(status().isOk())
                .andExpect(view().name("subir_entrenamiento"))
                .andExpect(content().string(allOf(
                        containsString("Plan inicial de movilidad y fuerza lumbar"),
                        containsString("<li>Movilidad de cadera</li>"),
                        containsString("<li>Puente de glúteo</li>"),
                        containsString("Progresar según tolerancia"),
                        containsString("Publicar entrenamiento"))));
    }

    @Test
    void seguimientoFisio_muestraElEntrenamientoActual() throws Exception {
        when(clienteKie.tarea(15L))
                .thenReturn(instancia(15, "SeguimientoFisio", "Seguimiento fisioterapéutico", "InProgress", PID));

        mockMvc.perform(get("/fisio1/tasks/15").with(user("fisio1").roles("FISIO1")))
                .andExpect(status().isOk())
                .andExpect(view().name("seguimiento_fisio"))
                .andExpect(content().string(allOf(
                        containsString("Entrenamiento actual"),
                        containsString("Plan inicial de movilidad y fuerza lumbar"),
                        containsString("Requiere seguimiento médico"),
                        containsString("Es necesario cambiar la prescripción"),
                        containsString("Completar seguimiento"))));
    }

    @Test
    void seguimientoMedico_muestraPacienteYSeguimientoDelFisio() throws Exception {
        SeguimientoFisio anterior = new SeguimientoFisio();
        anterior.setDolorActual(2);
        anterior.setAdherencia(85);
        anterior.setEvolucion("Mejora de la movilidad");
        Map<String, Object> variables = new java.util.HashMap<>(variablesHastaEntrenamiento());
        variables.put("seguimientoFisio", anterior);
        when(clienteKie.variables(PID)).thenReturn(variables);
        when(clienteKie.tarea(16L))
                .thenReturn(instancia(16, "SeguimientoMedico", "Seguimiento médico", "InProgress", PID));

        mockMvc.perform(get("/medico/tasks/16").with(user("medico").roles("MEDICO")))
                .andExpect(status().isOk())
                .andExpect(view().name("seguimiento_medico"))
                .andExpect(content().string(allOf(
                        containsString("Dolor lumbar recurrente"),
                        containsString("Mejora de la movilidad"),
                        containsString("85 %"),
                        containsString("El paciente necesita continuar en seguimiento"),
                        containsString("Completar seguimiento médico"))));
    }

    // ------------------------------------------------------------------ variables enviadas

    @Test
    void completeMedica_enviaEvaluacionMedicaTipada() throws Exception {
        when(clienteKie.tarea(1L))
                .thenReturn(instancia(1, "EvaluacionMedica", "Evaluación médica", "InProgress", PID));

        mockMvc.perform(post("/medico/tasks/1/evaluacion-medica").with(csrf()).with(user("medico").roles("MEDICO"))
                        .param("nombre", "Lucía").param("apellidos", "Martínez García").param("edad", "45")
                        .param("email", "paciente@example.com").param("peso", "72.5").param("altura", "168")
                        .param("nivelActividad", "MODERADO").param("objetivoPrincipal", "FUERZA")
                        .param("_necesitaRevisionFisio", "on"))
                .andExpect(redirectedUrl("/tasks"));

        Map<String, Object> variables = variablesEnviadas(1L, "medico");
        assertThat(variables).containsOnlyKeys("evaluacionMedica");
        EvaluacionMedica em = (EvaluacionMedica) variables.get("evaluacionMedica");
        assertThat(em.getNombre()).isEqualTo("Lucía");
        assertThat(em.getPeso()).isEqualTo(72.5);
        assertThat(em.getNivelActividad()).isEqualTo(NivelActividad.MODERADO);
        assertThat(em.getObjetivoPrincipal()).isEqualTo(ObjetivoPrincipal.FUERZA);
        assertThat(em.getNecesitaRevisionFisio()).isFalse();
    }

    @Test
    void completeFisica_enviaEvaluacionFisica() throws Exception {
        when(clienteKie.tarea(2L))
                .thenReturn(instancia(2, "EvaluacionFisica", "Evaluación física", "InProgress", PID));
        citaConfirmada(PID);

        mockMvc.perform(post("/fisio1/tasks/2/evaluacion-fisica").with(csrf()).with(user("fisio1").roles("FISIO1"))
                        .param("dolorEscala", "4").param("equilibrio", "MEDIO").param("fuerzaGeneral", "BAJO"))
                .andExpect(redirectedUrl("/tasks"));

        EvaluacionFisica ef = (EvaluacionFisica) variablesEnviadas(2L, "fisio1").get("evaluacionFisica");
        assertThat(ef.getDolorEscala()).isEqualTo(4);
        assertThat(ef.getEquilibrio()).isEqualTo(NivelFisico.MEDIO);
        assertThat(ef.getFuerzaGeneral()).isEqualTo(NivelFisico.BAJO);
    }

    @Test
    void completePrescripcion_enviaPrescripcionFisica() throws Exception {
        when(clienteKie.tarea(3L))
                .thenReturn(instancia(3, "PrescripcionFisica", "Prescripción física", "InProgress", PID));

        mockMvc.perform(post("/admin/tasks/3/prescripcion").with(csrf()).with(user("admin").roles("ADMIN"))
                        .param("duracionSemanas", "8").param("frecuenciaSemanal", "3")
                        .param("objetivoPrincipal", "Mejorar la movilidad"))
                .andExpect(redirectedUrl("/tasks"));

        PrescripcionFisica pf = (PrescripcionFisica) variablesEnviadas(3L, "admin").get("prescripcionFisica");
        assertThat(pf.getDuracionSemanas()).isEqualTo(8);
        assertThat(pf.getFrecuenciaSemanal()).isEqualTo(3);
    }

    @Test
    void completeEntrenamiento_guardaLosNombresDeLosEjerciciosActivosSeleccionados() throws Exception {
        when(clienteKie.tarea(4L))
                .thenReturn(instancia(4, "DisenoEntrenamiento", "Diseño de entrenamiento", "InProgress", PID));

        mockMvc.perform(post("/fisio2/tasks/4/entrenamiento").with(csrf()).with(user("fisio2").roles("FISIO2"))
                        .param("nombrePlan", "Plan de prueba")
                        .param("ejercicioIds", activoA.getId().toString(), activoB.getId().toString(),
                                inactivo.getId().toString()))
                .andExpect(redirectedUrl("/tasks"));

        Entrenamiento en = (Entrenamiento) variablesEnviadas(4L, "fisio2").get("entrenamiento");
        assertThat(en.getNombrePlan()).isEqualTo("Plan de prueba");
        assertThat(en.getEjerciciosSeleccionados()).isEqualTo("Ejercicio A de prueba\nEjercicio B de prueba");
    }

    @Test
    void completeEntrenamiento_sinEjercicios_noCompletaYMuestraError() throws Exception {
        when(clienteKie.tarea(5L))
                .thenReturn(instancia(5, "DisenoEntrenamiento", "Diseño de entrenamiento", "InProgress", PID));

        mockMvc.perform(post("/fisio2/tasks/5/entrenamiento").with(csrf()).with(user("fisio2").roles("FISIO2"))
                        .param("nombrePlan", "Plan sin ejercicios"))
                .andExpect(status().isOk())
                .andExpect(view().name("entrenamiento"))
                .andExpect(content().string(allOf(
                        containsString("Selecciona al menos un ejercicio del catálogo."),
                        containsString("value=\"Plan sin ejercicios\""))));

        verify(clienteKie, never()).completar(anyLong(), anyString(), any());
    }

    // ------------------------------------------------------------------ validación en servidor (coherente con resumen-api)

    @Test
    void completeMedica_datosDeContactoNoValidos_noCompletaYMuestraLosErrores() throws Exception {
        when(clienteKie.tarea(9L))
                .thenReturn(instancia(9, "EvaluacionMedica", "Evaluación médica", "InProgress", PID));

        // "   " pasa el required del HTML y "paciente..prueba@example.com" el type=email, pero no @NotBlank/@Email
        mockMvc.perform(post("/medico/tasks/9/evaluacion-medica").with(csrf()).with(user("medico").roles("MEDICO"))
                        .param("nombre", "   ").param("apellidos", "Martínez García")
                        .param("email", "paciente..prueba@example.com").param("necesitaRevisionFisio", "true"))
                .andExpect(status().isOk())
                .andExpect(view().name("evaluacion"))
                .andExpect(content().string(allOf(
                        containsString("El nombre del paciente es obligatorio."),
                        containsString("El email del paciente no es válido."),
                        // Lo escrito se conserva (Thymeleaf escapa los acentos en los atributos)
                        containsString("name=\"apellidos\" value=\"Mart&iacute;nez Garc&iacute;a\""))));

        verify(clienteKie, never()).completar(anyLong(), anyString(), any());
    }

    @Test
    void completePrescripcion_frecuenciaFueraDeRango_noCompleta() throws Exception {
        when(clienteKie.tarea(10L))
                .thenReturn(instancia(10, "PrescripcionFisica", "Prescripción física", "InProgress", PID));

        mockMvc.perform(post("/fisio1/tasks/10/prescripcion").with(csrf()).with(user("fisio1").roles("FISIO1"))
                        .param("duracionSemanas", "8").param("frecuenciaSemanal", "9"))
                .andExpect(status().isOk())
                .andExpect(view().name("prescripcion_fisica"))
                .andExpect(content().string(containsString("La frecuencia semanal debe estar entre 1 y 7 días.")));

        verify(clienteKie, never()).completar(anyLong(), anyString(), any());
    }

    @Test
    void completeEntrenamiento_nombreDelPlanEnBlanco_noCompleta() throws Exception {
        when(clienteKie.tarea(17L))
                .thenReturn(instancia(17, "DisenoEntrenamiento", "Diseño de entrenamiento", "InProgress", PID));

        mockMvc.perform(post("/fisio2/tasks/17/entrenamiento").with(csrf()).with(user("fisio2").roles("FISIO2"))
                        .param("nombrePlan", "  ").param("ejercicioIds", activoA.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(view().name("entrenamiento"))
                .andExpect(content().string(containsString("El nombre del plan es obligatorio.")));

        verify(clienteKie, never()).completar(anyLong(), anyString(), any());
    }

    @ParameterizedTest(name = "requiereMedico={0}, cambia={1} -> cambiaPrescripcion={2}")
    @CsvSource({"true,true,false", "true,false,false", "false,true,true", "false,false,false"})
    void completeSeguimientoFisio_reglasDeCambiaPrescripcion(boolean requiereMedico, boolean cambia,
                                                             boolean esperado) throws Exception {
        when(clienteKie.tarea(6L))
                .thenReturn(instancia(6, "SeguimientoFisio", "Seguimiento fisioterapéutico", "InProgress", PID));

        mockMvc.perform(post("/fisio1/tasks/6/seguimiento-fisio").with(csrf()).with(user("fisio1").roles("FISIO1"))
                        .param("dolorActual", "2").param("adherencia", "85")
                        .param("requiereSeguimientoMedico", String.valueOf(requiereMedico))
                        .param("cambiaPrescripcion", String.valueOf(cambia)))
                .andExpect(redirectedUrl("/tasks"));

        Map<String, Object> variables = variablesEnviadas(6L, "fisio1");
        assertThat(variables).containsOnlyKeys("seguimientoFisio", "cambiaPrescripcion");
        assertThat(variables.get("cambiaPrescripcion")).isEqualTo(esperado);
        SeguimientoFisio sf = (SeguimientoFisio) variables.get("seguimientoFisio");
        assertThat(sf.getRequiereSeguimientoMedico()).isEqualTo(requiereMedico);
        assertThat(sf.getCambiaPrescripcion()).isEqualTo(esperado);
        assertThat(sf.getAdherencia()).isEqualTo(85);
    }

    @Test
    void completeSeguimientoFisio_sinCasillasEnviaFalseExplicito() throws Exception {
        when(clienteKie.tarea(7L))
                .thenReturn(instancia(7, "SeguimientoFisio", "Seguimiento fisioterapéutico", "InProgress", PID));

        mockMvc.perform(post("/fisio1/tasks/7/seguimiento-fisio").with(csrf()).with(user("fisio1").roles("FISIO1"))
                        .param("dolorActual", "1"))
                .andExpect(redirectedUrl("/tasks"));

        assertThat(variablesEnviadas(7L, "fisio1")).containsEntry("cambiaPrescripcion", false);
    }

    @ParameterizedTest(name = "continuar={0}, cambia={1} -> cambiaPrescripcion={2}")
    @CsvSource({"false,true,false", "false,false,false", "true,true,true", "true,false,false"})
    void completeSeguimientoMedico_reglasDeCambiaPrescripcion(boolean continuar, boolean cambia,
                                                              boolean esperado) throws Exception {
        when(clienteKie.tarea(8L))
                .thenReturn(instancia(8, "SeguimientoMedico", "Seguimiento médico", "InProgress", PID));

        mockMvc.perform(post("/medico/tasks/8/seguimiento-medico").with(csrf()).with(user("medico").roles("MEDICO"))
                        .param("evolucionClinica", "Estable")
                        .param("necesitaContinuar", String.valueOf(continuar))
                        .param("cambiaPrescripcion", String.valueOf(cambia)))
                .andExpect(redirectedUrl("/tasks"));

        Map<String, Object> variables = variablesEnviadas(8L, "medico");
        assertThat(variables).containsOnlyKeys("seguimientoMedico", "cambiaPrescripcion");
        assertThat(variables.get("cambiaPrescripcion")).isEqualTo(esperado);
        SeguimientoMedico sm = (SeguimientoMedico) variables.get("seguimientoMedico");
        assertThat(sm.getNecesitaContinuar()).isEqualTo(continuar);
        assertThat(sm.getEvolucionClinica()).isEqualTo("Estable");
    }
}

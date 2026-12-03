package es.prescripcionejercicio.resumenapi.web;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import es.prescripcionejercicio.resumenapi.dto.CrearResumenRequest;
import es.prescripcionejercicio.resumenapi.dto.ResumenResponse;
import es.prescripcionejercicio.resumenapi.service.ResumenEntrenamientoService;
import es.prescripcionejercicio.resumenapi.service.ResumenEntrenamientoService.Consulta;
import es.prescripcionejercicio.resumenapi.service.ResumenEntrenamientoService.Estado;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = ResumenRestController.class, properties = "resumen.api.clave=" + ResumenRestControllerTest.CLAVE)
class ResumenRestControllerTest {

    static final String CLAVE = "clave-de-prueba";
    private static final String TOKEN = "8bf660bd-1d7f-4f6e-9a39-2f6d3c1b0a11";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ResumenEntrenamientoService service;

    private static final String CUERPO_VALIDO = """
            {"processInstanceId":9999,"nombrePaciente":"Lucía","apellidosPaciente":"Martínez García",
             "emailPaciente":"paciente@example.com","nombrePlan":"Plan inicial de movilidad y fuerza lumbar",
             "duracionSemanas":8,"frecuenciaSemanal":3,"indicacionesGenerales":"Calentar 5 minutos",
             "observacionesEntrenador":"Progresar según tolerancia",
             "ejerciciosSeleccionados":"Movilidad de cadera\\nPuente de glúteo"}
            """;

    private static ResumenResponse resumen() {
        return new ResumenResponse(17L, 9999L, "Lucía", "Martínez García", "paciente@example.com",
                "Plan inicial de movilidad y fuerza lumbar", 8, 3, "Calentar 5 minutos",
                "Progresar según tolerancia", "Movilidad de cadera\nPuente de glúteo", TOKEN,
                LocalDateTime.of(2026, 8, 29, 18, 41, 39, 729448000), 1, 1, null);
    }

    @Test
    void post_valido_devuelve201ConTokenYLocation() throws Exception {
        when(service.crear(any(CrearResumenRequest.class))).thenReturn(resumen());

        mockMvc.perform(post("/api/resumenes").header(ClaveApiFilter.CABECERA, CLAVE)
                        .contentType(MediaType.APPLICATION_JSON).content(CUERPO_VALIDO))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/resumenes/" + TOKEN))
                .andExpect(jsonPath("$.id").value(17))
                .andExpect(jsonPath("$.processInstanceId").value(9999))
                .andExpect(jsonPath("$.tokenAcceso").value(TOKEN))
                .andExpect(jsonPath("$.duracionSemanas").value(8))
                .andExpect(jsonPath("$.fechaCreacion").value("2026-08-29T18:41:39.729448"));
    }

    @Test
    void sinClaveDeApiOIncorrecta_devuelve401() throws Exception {
        mockMvc.perform(post("/api/resumenes").contentType(MediaType.APPLICATION_JSON).content(CUERPO_VALIDO))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/resumenes/{token}", TOKEN).header(ClaveApiFilter.CABECERA, "otra"))
                .andExpect(status().isUnauthorized());
        verify(service, never()).crear(any());
    }

    @Test
    void post_invalido_devuelve400SinGuardar() throws Exception {
        String sinPlanNiFrecuencia = """
                {"processInstanceId":1,"nombrePaciente":"Lucía","apellidosPaciente":"Martínez García",
                 "duracionSemanas":0,"ejerciciosSeleccionados":"Caminata suave"}
                """;

        mockMvc.perform(post("/api/resumenes").header(ClaveApiFilter.CABECERA, CLAVE)
                        .contentType(MediaType.APPLICATION_JSON).content(sinPlanNiFrecuencia))
                .andExpect(status().isBadRequest());

        verify(service, never()).crear(any());
    }

    @Test
    void post_textoMasLargoQueLaColumna_devuelve400() throws Exception {
        String planDemasiadoLargo = CUERPO_VALIDO.replace("Plan inicial de movilidad y fuerza lumbar", "x".repeat(256));

        mockMvc.perform(post("/api/resumenes").header(ClaveApiFilter.CABECERA, CLAVE)
                        .contentType(MediaType.APPLICATION_JSON).content(planDemasiadoLargo))
                .andExpect(status().isBadRequest());

        verify(service, never()).crear(any());
    }

    @Test
    void get_tokenExistente_devuelve200() throws Exception {
        when(service.consultar(TOKEN)).thenReturn(new Consulta(Estado.DISPONIBLE, resumen()));

        mockMvc.perform(get("/api/resumenes/{token}", TOKEN).header(ClaveApiFilter.CABECERA, CLAVE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombrePlan").value("Plan inicial de movilidad y fuerza lumbar"))
                .andExpect(jsonPath("$.ejerciciosSeleccionados").value("Movilidad de cadera\nPuente de glúteo"));
    }

    @Test
    void get_tokenInexistente_devuelve404() throws Exception {
        when(service.consultar("no-existe")).thenReturn(new Consulta(Estado.NO_EXISTE, null));

        mockMvc.perform(get("/api/resumenes/{token}", "no-existe").header(ClaveApiFilter.CABECERA, CLAVE))
                .andExpect(status().isNotFound());
    }

    @Test
    void get_enlaceCaducadoORevocado_devuelve410() throws Exception {
        when(service.consultar(TOKEN)).thenReturn(new Consulta(Estado.NO_DISPONIBLE, null));

        mockMvc.perform(get("/api/resumenes/{token}", TOKEN).header(ClaveApiFilter.CABECERA, CLAVE))
                .andExpect(status().isGone());
    }

    @Test
    void delete_revocaElEnlace() throws Exception {
        when(service.revocar(TOKEN)).thenReturn(true);
        when(service.revocar("no-existe")).thenReturn(false);

        mockMvc.perform(delete("/api/resumenes/{token}", TOKEN).header(ClaveApiFilter.CABECERA, CLAVE))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/resumenes/{token}", "no-existe").header(ClaveApiFilter.CABECERA, CLAVE))
                .andExpect(status().isNotFound());
    }
}

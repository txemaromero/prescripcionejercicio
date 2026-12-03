package es.prescripcionejercicio.web;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.restclient.test.MockServerRestClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.client.MockRestServiceServer;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import es.prescripcionejercicio.PruebaWebBase;
import es.prescripcionejercicio.entity.EmailEnvio;
import es.prescripcionejercicio.entity.TipoNotificacion;
import es.prescripcionejercicio.model.EventoEmail;
import es.prescripcionejercicio.repository.EmailEnvioRepository;

import static es.prescripcionejercicio.DatosPrueba.JSON_RESUMEN;
import static es.prescripcionejercicio.DatosPrueba.instancia;
import static es.prescripcionejercicio.DatosPrueba.variablesHastaEntrenamiento;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Publicación del entrenamiento con el ResumenApiClient real enlazado a MockRestServiceServer:
 * solo con 201 se completa la tarea; el resumen es público y el token inexistente da 404.
 */
@Import(PublicacionEntrenamientoTest.ResumenApiSimulado.class)
class PublicacionEntrenamientoTest extends PruebaWebBase {

    private static final String TOKEN = "8bf660bd-1d7f-4f6e-9a39-2f6d3c1b0a11";

    @TestConfiguration
    static class ResumenApiSimulado {
        @Bean
        MockServerRestClientCustomizer mockServerRestClientCustomizer() {
            return new MockServerRestClientCustomizer();
        }
    }

    @Autowired
    private MockServerRestClientCustomizer customizer;

    @Autowired
    private EmailEnvioRepository emailEnvioRepository;

    private MockRestServiceServer resumenApi;

    @BeforeEach
    void preparar() {
        resumenApi = customizer.getServer();
        resumenApi.reset();
        when(clienteKie.tarea(40L))
                .thenReturn(instancia(40, "SubirEntrenamiento", "Subir entrenamiento", "InProgress", 77));
        when(clienteKie.variables(77L)).thenReturn(variablesHastaEntrenamiento());
    }

    @Test
    void publicar_201_completaLaTareaYRedirigeAlResumen() throws Exception {
        resumenApi.expect(requestTo("http://localhost:9091/api/resumenes"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.processInstanceId").value(77))
                .andExpect(jsonPath("$.nombrePaciente").value("Lucía"))
                .andExpect(jsonPath("$.apellidosPaciente").value("Martínez García"))
                .andExpect(jsonPath("$.emailPaciente").value("paciente@example.com"))
                .andExpect(jsonPath("$.nombrePlan").value("Plan inicial de movilidad y fuerza lumbar"))
                .andExpect(jsonPath("$.duracionSemanas").value(8))
                .andExpect(jsonPath("$.frecuenciaSemanal").value(3))
                .andExpect(jsonPath("$.ejerciciosSeleccionados").value("Movilidad de cadera\nPuente de glúteo"))
                .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(JSON_RESUMEN));

        when(emailKafkaProducer.publicar(any())).thenReturn(CompletableFuture.completedFuture(null));

        mockMvc.perform(post("/fisio2/tasks/40/subir-entrenamiento").with(csrf()).with(user("fisio2").roles("FISIO2")))
                .andExpect(redirectedUrl("/entrenamiento/resumen/" + TOKEN))
                .andExpect(flash().attribute("mensaje", containsString("Se ha enviado al paciente el enlace")));

        verify(clienteKie).completar(40L, "fisio2", Map.of());
        resumenApi.verify();
        // Mejora 13.6: correo con el enlace al resumen por el canal de notificaciones
        EmailEnvio correo = emailEnvioRepository.findAll().stream()
                .filter(e -> e.getProcessInstanceId() == 77L && e.getTipo() == TipoNotificacion.RESUMEN)
                .findFirst().orElseThrow();
        assertThat(correo.getTokenResumen()).isEqualTo(TOKEN);
        assertThat(correo.getEmailDestino()).isEqualTo("paciente@example.com");
        verify(emailKafkaProducer).publicar(new EventoEmail("Lucía", "Martínez García", "paciente@example.com",
                correo.getId(), correo.getTokenRespuesta()));
    }

    @Test
    void resumen_versionAntigua_avisaYEnlazaLaVersionVigente() throws Exception {
        String vigente = "3c5d7e9f-1a2b-4c6d-8e0f-123456789abc";
        String json = JSON_RESUMEN.strip();
        json = json.substring(0, json.length() - 1)
                + ",\"version\":1,\"ultimaVersion\":2,\"tokenUltimaVersion\":\"" + vigente + "\"}";
        resumenApi.expect(requestTo("http://localhost:9091/api/resumenes/" + TOKEN))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
        resumenApi.expect(requestTo("http://localhost:9091/api/resumenes/" + TOKEN))
                .andRespond(withSuccess(JSON_RESUMEN, MediaType.APPLICATION_JSON));

        mockMvc.perform(get("/entrenamiento/resumen/" + TOKEN))
                .andExpect(status().isOk())
                .andExpect(content().string(allOf(
                        containsString("Existe una versión más reciente de este plan (versión 2)."),
                        containsString("href=\"/entrenamiento/resumen/" + vigente + "\""),
                        containsString("1 · publicada el 29/08/2026"))));

        // Sin datos de versionado (resumen-api anterior): versión 1 y sin aviso
        mockMvc.perform(get("/entrenamiento/resumen/" + TOKEN))
                .andExpect(status().isOk())
                .andExpect(content().string(allOf(
                        containsString("1 · publicada el 29/08/2026"),
                        not(containsString("Existe una versión más reciente")))));
    }

    @Test
    void resumen_muestraElAvisoDePublicacionSoloEnPantalla() throws Exception {
        resumenApi.expect(requestTo("http://localhost:9091/api/resumenes/" + TOKEN))
                .andRespond(withSuccess(JSON_RESUMEN, MediaType.APPLICATION_JSON));

        String html = mockMvc.perform(get("/entrenamiento/resumen/" + TOKEN)
                        .flashAttr("mensaje", "Entrenamiento publicado. Se ha enviado al paciente el enlace a este resumen."))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        // Dentro del bloque que no se imprime y antes de los datos del paciente
        int bloque = html.indexOf("<div class=\"no-imprimir\">");
        int aviso = html.indexOf("<div class=\"mensaje mensaje-exito\">Entrenamiento publicado.");
        int cierre = html.indexOf("</div>", aviso + 1);
        assertThat(bloque).isPositive();
        assertThat(aviso).isGreaterThan(bloque);
        assertThat(html.indexOf("</div>", cierre + 1)).isLessThan(html.indexOf("<h2>Paciente</h2>"));
    }

    @Test
    void resumenPdf_seGeneraEnElServidorConTodosLosBloques() throws Exception {
        resumenApi.expect(requestTo("http://localhost:9091/api/resumenes/" + TOKEN))
                .andRespond(withSuccess(JSON_RESUMEN, MediaType.APPLICATION_JSON));

        MockHttpServletResponse respuesta = mockMvc.perform(get("/entrenamiento/resumen/" + TOKEN + "/pdf"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("Content-Disposition", "inline; filename=\"entrenamiento-v1.pdf\""))
                .andReturn().getResponse();

        byte[] pdf = respuesta.getContentAsByteArray();
        assertThat(new String(pdf, 0, 5, java.nio.charset.StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        PdfReader lector = new PdfReader(pdf);
        StringBuilder texto = new StringBuilder();
        PdfTextExtractor extractor = new PdfTextExtractor(lector);
        for (int pagina = 1; pagina <= lector.getNumberOfPages(); pagina++) {
            texto.append(extractor.getTextFromPage(pagina)).append('\n');
        }
        lector.close();
        assertThat(texto.toString()).contains("Resumen de entrenamiento", "Plan inicial de movilidad y fuerza lumbar",
                "Lucía", "Martínez García", "paciente@example.com", "8 semanas", "3 días por semana",
                "Calentar 5 minutos", "Movilidad de cadera", "Puente de glúteo", "Observaciones del entrenador",
                "publicada el 29/08/2026");
    }

    @Test
    void resumenPdf_enlaceRevocadoOInexistente_muestraLaPaginaDeError() throws Exception {
        resumenApi.expect(requestTo("http://localhost:9091/api/resumenes/" + TOKEN))
                .andRespond(withStatus(HttpStatus.GONE));
        resumenApi.expect(requestTo("http://localhost:9091/api/resumenes/no-existe")).andRespond(withResourceNotFound());

        mockMvc.perform(get("/entrenamiento/resumen/" + TOKEN + "/pdf"))
                .andExpect(status().isGone())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(containsString("Enlace caducado o revocado")));
        mockMvc.perform(get("/entrenamiento/resumen/no-existe/pdf"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("Resumen no encontrado")));
    }

    @Test
    void publicar_errorDeResumenApi_noCompletaLaTarea() throws Exception {
        resumenApi.expect(requestTo("http://localhost:9091/api/resumenes")).andRespond(withServerError());

        mockMvc.perform(post("/fisio2/tasks/40/subir-entrenamiento").with(csrf()).with(user("fisio2").roles("FISIO2")))
                .andExpect(redirectedUrl("/fisio2/tasks/40"))
                .andExpect(flash().attribute("error", containsString("La tarea sigue pendiente")));

        verify(clienteKie, never()).completar(anyLong(), anyString(), any());
    }

    @Test
    void publicar_tareaYaCompletada_noCreaOtroResumen() throws Exception {
        // Reenvío desde una página antigua: ninguna petición a resumen-api (el servidor simulado no espera ninguna)
        when(clienteKie.tarea(40L))
                .thenReturn(instancia(40, "SubirEntrenamiento", "Subir entrenamiento", "Completed", 77));

        mockMvc.perform(post("/fisio2/tasks/40/subir-entrenamiento").with(csrf()).with(user("fisio2").roles("FISIO2")))
                .andExpect(redirectedUrl("/tasks"))
                .andExpect(flash().attribute("error", containsString("ya no está pendiente de publicación")));

        resumenApi.verify();
        verify(clienteKie, never()).completar(anyLong(), anyString(), any());
    }

    @Test
    void publicar_resumenApiCaido_noCompletaLaTarea() throws Exception {
        resumenApi.expect(requestTo("http://localhost:9091/api/resumenes"))
                .andRespond(withException(new IOException("Connection refused")));

        mockMvc.perform(post("/fisio2/tasks/40/subir-entrenamiento").with(csrf()).with(user("fisio2").roles("FISIO2")))
                .andExpect(redirectedUrl("/fisio2/tasks/40"));

        verify(clienteKie, never()).completar(anyLong(), anyString(), any());
    }

    @Test
    void resumen_esPublicoYMuestraTodosLosBloques() throws Exception {
        resumenApi.expect(requestTo("http://localhost:9091/api/resumenes/" + TOKEN))
                .andRespond(withSuccess(JSON_RESUMEN, MediaType.APPLICATION_JSON));

        mockMvc.perform(get("/entrenamiento/resumen/" + TOKEN))
                .andExpect(status().isOk())
                .andExpect(content().string(allOf(
                        containsString("Paciente"), containsString("Martínez García"),
                        containsString("paciente@example.com"),
                        containsString("Entrenamiento asignado"), containsString("8 semanas"),
                        containsString("3 días por semana"),
                        containsString("Indicaciones generales"), containsString("Calentar 5 minutos"),
                        containsString("<li>Movilidad de cadera</li>"), containsString("<li>Puente de glúteo</li>"),
                        containsString("Observaciones del entrenador"),
                        containsString("window.print()"), containsString("Descargar PDF"),
                        containsString("href=\"/entrenamiento/resumen/" + TOKEN + "/pdf\""),
                        containsString("Acceso del paciente"), containsString(TOKEN),
                        not(containsString("Volver a tareas")))));
    }

    @Test
    void resumen_conSesion_muestraLosBotonesDeNavegacion() throws Exception {
        resumenApi.expect(requestTo("http://localhost:9091/api/resumenes/" + TOKEN))
                .andRespond(withSuccess(JSON_RESUMEN, MediaType.APPLICATION_JSON));

        mockMvc.perform(get("/entrenamiento/resumen/" + TOKEN).with(user("fisio2").roles("FISIO2")))
                .andExpect(status().isOk())
                .andExpect(content().string(allOf(containsString("Volver a tareas"), containsString("Volver al inicio"))));
    }

    @Test
    void resumen_tokenInexistente_404() throws Exception {
        resumenApi.expect(requestTo("http://localhost:9091/api/resumenes/no-existe")).andRespond(withResourceNotFound());

        mockMvc.perform(get("/entrenamiento/resumen/no-existe"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("Resumen no encontrado")));
    }

    @Test
    void resumen_enlaceCaducadoORevocado_410() throws Exception {
        resumenApi.expect(requestTo("http://localhost:9091/api/resumenes/" + TOKEN))
                .andExpect(header("X-API-Key", "clave-app-web"))
                .andRespond(withStatus(HttpStatus.GONE));

        mockMvc.perform(get("/entrenamiento/resumen/" + TOKEN))
                .andExpect(status().isGone())
                .andExpect(content().string(containsString("Enlace caducado o revocado")));
    }

    @Test
    void admin_revocaElEnlaceDelResumen() throws Exception {
        resumenApi.expect(requestTo("http://localhost:9091/api/resumenes/" + TOKEN))
                .andExpect(method(HttpMethod.DELETE))
                .andExpect(header("X-API-Key", "clave-app-web"))
                .andRespond(withNoContent());

        mockMvc.perform(post("/admin/resumenes/" + TOKEN + "/revocar").with(csrf()).with(user("admin").roles("ADMIN")))
                .andExpect(redirectedUrl("/admin"))
                .andExpect(flash().attribute("mensaje", containsString("Enlace revocado")));
        resumenApi.verify();

        mockMvc.perform(post("/admin/resumenes/" + TOKEN + "/revocar").with(csrf()).with(user("fisio2").roles("FISIO2")))
                .andExpect(status().isForbidden());
    }

    @Test
    void resumen_resumenApiCaido_503() throws Exception {
        resumenApi.expect(requestTo("http://localhost:9091/api/resumenes/" + TOKEN))
                .andRespond(withException(new IOException("Connection refused")));

        mockMvc.perform(get("/entrenamiento/resumen/" + TOKEN))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().string(containsString("Resumen no disponible")));
    }
}

package es.prescripcionejercicio.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.PruebaWebBase;
import es.prescripcionejercicio.client.ResumenApiClient;
import es.prescripcionejercicio.entity.Ejercicio;
import es.prescripcionejercicio.model.ResumenResponse;
import es.prescripcionejercicio.repository.EjercicioRepository;
import es.prescripcionejercicio.repository.EventoAuditoriaRepository;

/** Mejora 12: imagen y vídeo de los ejercicios del catálogo, en el resumen del paciente y en su PDF. */
@Transactional
class MultimediaEjerciciosTest extends PruebaWebBase {

    /** PNG de 1×1 píxeles. */
    private static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==");

    @MockitoBean
    private ResumenApiClient resumenApiClient;

    @Autowired
    private EjercicioRepository ejercicios;

    @Autowired
    private EventoAuditoriaRepository auditoria;

    private Ejercicio ejercicio(String nombre) {
        return ejercicios.findAll().stream().filter(e -> e.getNombre().equals(nombre)).findFirst().orElseThrow();
    }

    private void subir(long id, byte[] contenido, String nombreArchivo) throws Exception {
        mockMvc.perform(multipart("/admin/catalogo/ejercicios/{id}/imagen", id)
                .file(new MockMultipartFile("imagen", nombreArchivo, "application/octet-stream", contenido))
                .with(csrf()).with(user("admin").roles("ADMIN")));
    }

    @Test
    void elFormatoSeReconocePorElContenidoNoPorElNombre() {
        assertThat(es.prescripcionejercicio.service.MultimediaPrueba.tipo(PNG)).isEqualTo("image/png");
        assertThat(es.prescripcionejercicio.service.MultimediaPrueba.tipo(new byte[] {(byte) 0xFF, (byte) 0xD8,
                (byte) 0xFF, 0x00})).isEqualTo("image/jpeg");
        assertThat(es.prescripcionejercicio.service.MultimediaPrueba.tipo("RIFF\0\0\0\0WEBPVP8 ".getBytes(
                StandardCharsets.ISO_8859_1))).isEqualTo("image/webp");
        assertThat(es.prescripcionejercicio.service.MultimediaPrueba.tipo("GIF89a....".getBytes(
                StandardCharsets.ISO_8859_1))).isNull();
        assertThat(es.prescripcionejercicio.service.MultimediaPrueba.tipo("<svg xmlns=\"http://www.w3.org/2000/svg\"/>"
                .getBytes(StandardCharsets.UTF_8))).isNull();
    }

    @Test
    void elAdministradorSubeLaImagenYCualquieraLaVeConCache() throws Exception {
        Ejercicio puente = ejercicio("Puente de glúteo");

        mockMvc.perform(multipart("/admin/catalogo/ejercicios/{id}/imagen", puente.getId())
                        .file(new MockMultipartFile("imagen", "puente.png", "image/png", PNG))
                        .with(csrf()).with(user("admin").roles("ADMIN")))
                .andExpect(flash().attribute("mensaje", containsString("Imagen de «Puente de glúteo» guardada")));

        Ejercicio guardado = ejercicios.findById(puente.getId()).orElseThrow();
        assertThat(guardado.getImagenTipo()).isEqualTo("image/png");
        assertThat(guardado.getImagenRuta()).isEqualTo("/catalogo/ejercicios/" + puente.getId() + "/imagen?v=1");
        mockMvc.perform(get(guardado.getImagenRuta()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/png"))
                .andExpect(header().string("Cache-Control", containsString("max-age=604800")))
                .andExpect(content().bytes(PNG));
        assertThat(auditoria.findByAccionOrderByIdDesc("CATALOGO_IMAGEN_CAMBIADA")).isNotEmpty();

        // Una imagen nueva cambia la versión de la URL; quitarla deja el ejercicio sin imagen
        subir(puente.getId(), PNG, "otra.png");
        assertThat(ejercicios.findById(puente.getId()).orElseThrow().getImagenVersion()).isEqualTo(2);
        mockMvc.perform(post("/admin/catalogo/ejercicios/{id}/imagen/borrar", puente.getId())
                .with(csrf()).with(user("admin").roles("ADMIN")));
        assertThat(ejercicios.findById(puente.getId()).orElseThrow().isTieneImagen()).isFalse();
        mockMvc.perform(get("/catalogo/ejercicios/{id}/imagen", puente.getId())).andExpect(status().isNotFound());
    }

    @Test
    void seRechazanLosArchivosQueNoSonImagenesYLosDemasiadoGrandes() throws Exception {
        Ejercicio plancha = ejercicio("Sentadilla asistida");

        mockMvc.perform(multipart("/admin/catalogo/ejercicios/{id}/imagen", plancha.getId())
                        .file(new MockMultipartFile("imagen", "falsa.png", "image/png",
                                "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8)))
                        .with(csrf()).with(user("admin").roles("ADMIN")))
                .andExpect(flash().attribute("error", containsString("Formato no admitido")));
        byte[] grande = Arrays.copyOf(PNG, 2048 * 1024 + 1);
        mockMvc.perform(multipart("/admin/catalogo/ejercicios/{id}/imagen", plancha.getId())
                        .file(new MockMultipartFile("imagen", "grande.png", "image/png", grande))
                        .with(csrf()).with(user("admin").roles("ADMIN")))
                .andExpect(flash().attribute("error", containsString("tamaño máximo")));

        assertThat(ejercicios.findById(plancha.getId()).orElseThrow().isTieneImagen()).isFalse();
    }

    @Test
    void soloElAdministradorCambiaLaMultimedia() throws Exception {
        Ejercicio plancha = ejercicio("Sentadilla asistida");

        mockMvc.perform(multipart("/admin/catalogo/ejercicios/{id}/imagen", plancha.getId())
                        .file(new MockMultipartFile("imagen", "p.png", "image/png", PNG))
                        .with(csrf()).with(user("fisio2").roles("FISIO2")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/catalogo/ejercicios/{id}/video", plancha.getId())
                        .param("videoUrl", "https://videos.example.com/plancha")
                        .with(csrf()).with(user("fisio2").roles("FISIO2")))
                .andExpect(status().isForbidden());
    }

    @Test
    void elVideoDebeSerUnEnlaceHttps() throws Exception {
        Ejercicio plancha = ejercicio("Sentadilla asistida");

        mockMvc.perform(post("/admin/catalogo/ejercicios/{id}/video", plancha.getId())
                        .param("videoUrl", "javascript:alert(1)").with(csrf()).with(user("admin").roles("ADMIN")))
                .andExpect(flash().attribute("error", containsString("https")));
        mockMvc.perform(post("/admin/catalogo/ejercicios/{id}/video", plancha.getId())
                        .param("videoUrl", "http://videos.example.com/plancha").with(csrf()).with(user("admin").roles("ADMIN")))
                .andExpect(flash().attribute("error", containsString("https")));
        mockMvc.perform(post("/admin/catalogo/ejercicios/{id}/video", plancha.getId())
                        .param("videoUrl", " https://videos.example.com/plancha ").with(csrf())
                        .with(user("admin").roles("ADMIN")))
                .andExpect(flash().attribute("mensaje", containsString("Vídeo de «Sentadilla asistida» guardado")));
        assertThat(ejercicios.findById(plancha.getId()).orElseThrow().getVideoUrl())
                .isEqualTo("https://videos.example.com/plancha");

        mockMvc.perform(post("/admin/catalogo/ejercicios/{id}/video", plancha.getId())
                .param("videoUrl", "").with(csrf()).with(user("admin").roles("ADMIN")));
        assertThat(ejercicios.findById(plancha.getId()).orElseThrow().getVideoUrl()).isNull();
    }

    @Test
    void elResumenDelPacienteYSuPdfMuestranComoSeHaceCadaEjercicio() throws Exception {
        Ejercicio puente = ejercicio("Puente de glúteo");
        subir(puente.getId(), PNG, "puente.png");
        mockMvc.perform(post("/admin/catalogo/ejercicios/{id}/video", puente.getId())
                .param("videoUrl", "https://videos.example.com/puente").with(csrf()).with(user("admin").roles("ADMIN")));
        ResumenResponse resumen = new ResumenResponse();
        resumen.setNombrePlan("Plan de prueba");
        resumen.setNombrePaciente("Lucía");
        resumen.setApellidosPaciente("Martínez García");
        resumen.setDuracionSemanas(8);
        resumen.setFrecuenciaSemanal(3);
        resumen.setEjerciciosSeleccionados("Puente de glúteo\nCaminata suave");
        resumen.setTokenAcceso("token-multimedia");
        resumen.setVersion(1);
        when(resumenApiClient.consultarResumen("token-multimedia"))
                .thenReturn(new ResumenApiClient.Consulta(ResumenApiClient.Estado.DISPONIBLE, resumen));

        mockMvc.perform(get("/entrenamiento/resumen/token-multimedia"))
                .andExpect(status().isOk())
                .andExpect(content().string(allOf(
                        containsString("src=\"/catalogo/ejercicios/" + puente.getId() + "/imagen?v=1\""),
                        containsString("href=\"https://videos.example.com/puente\""),
                        containsString("Ver vídeo"),
                        // Sin multimedia, el ejercicio se lista como antes
                        containsString("<li>Caminata suave</li>"))));

        byte[] pdf = mockMvc.perform(get("/entrenamiento/resumen/token-multimedia/pdf"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(pdf, StandardCharsets.ISO_8859_1)).contains("/Subtype/Image");
    }
}

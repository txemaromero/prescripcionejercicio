package es.prescripcionejercicio.web;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Optional;

import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import es.prescripcionejercicio.client.ResumenApiClient;
import es.prescripcionejercicio.client.ResumenApiException;
import es.prescripcionejercicio.model.ResumenResponse;
import es.prescripcionejercicio.service.AdherenciaService;
import es.prescripcionejercicio.service.AuditoriaService;
import es.prescripcionejercicio.service.MultimediaEjercicios;
import es.prescripcionejercicio.service.ResumenPdfService;

/** Consulta pública del entrenamiento publicado (enlace con token, sin login), en HTML o en PDF. */
@Controller
public class ResumenViewController {

    private static final Logger log = LoggerFactory.getLogger(ResumenViewController.class);
    private static final String VISTA_ERROR = "resumen_no_encontrado";

    private final ResumenApiClient resumenApiClient;
    private final AuditoriaService auditoriaService;
    private final ResumenPdfService resumenPdfService;
    private final MultimediaEjercicios multimedia;
    private final AdherenciaService adherencia;
    private final Clock reloj;

    public ResumenViewController(ResumenApiClient resumenApiClient, AuditoriaService auditoriaService,
                                 ResumenPdfService resumenPdfService, MultimediaEjercicios multimedia,
                                 AdherenciaService adherencia, Clock reloj) {
        this.resumenApiClient = resumenApiClient;
        this.auditoriaService = auditoriaService;
        this.resumenPdfService = resumenPdfService;
        this.multimedia = multimedia;
        this.adherencia = adherencia;
        this.reloj = reloj;
    }

    /**
     * Mejora 13: el paciente registra una sesión hecha desde su enlace (sin login; con CSRF y el límite de peticiones
     * de las rutas públicas). Si el enlace ya no vale, la página del resumen muestra el motivo.
     */
    @PostMapping("/entrenamiento/resumen/{token}/sesiones")
    public String registrarSesion(@PathVariable String token, @RequestParam(required = false) String fecha,
                                  @RequestParam(required = false) Integer dolor,
                                  @RequestParam(required = false) Integer esfuerzo,
                                  @RequestParam(required = false) String comentario,
                                  RedirectAttributes redirectAttributes) {
        ResumenApiClient.Consulta consulta;
        try {
            consulta = resumenApiClient.consultarResumen(token);
        } catch (ResumenApiException e) {
            redirectAttributes.addFlashAttribute("errorSesion",
                    "El servicio no está disponible: inténtalo de nuevo más tarde.");
            return "redirect:/entrenamiento/resumen/" + token;
        }
        if (consulta.estado() != ResumenApiClient.Estado.DISPONIBLE) {
            return "redirect:/entrenamiento/resumen/" + token;
        }
        ResumenResponse resumen = consulta.resumen();
        LocalDate dia;
        try {
            dia = fecha == null || fecha.isBlank() ? null : LocalDate.parse(fecha.strip());
        } catch (DateTimeParseException e) {
            dia = null;
        }
        Optional<String> error = adherencia.registrar(resumen.getProcessInstanceId(),
                resumen.getVersion() == null ? 1 : resumen.getVersion(),
                inicio(resumen), dia, dolor, esfuerzo, comentario);
        // Mensajes propios de la sección de progreso (la página salta a ella)
        if (error.isPresent()) {
            redirectAttributes.addFlashAttribute("errorSesion", error.get());
        } else {
            auditoriaService.registrar(AuditoriaService.PACIENTE, "SESION_REGISTRADA", "Sesión del " + dia,
                    resumen.getProcessInstanceId());
            redirectAttributes.addFlashAttribute("mensajeSesion", "Sesión registrada. ¡Buen trabajo!");
        }
        return "redirect:/entrenamiento/resumen/" + token + "#progreso";
    }

    /** Inicio del plan que ve el paciente: la publicación de esa versión. */
    private static LocalDate inicio(ResumenResponse resumen) {
        return resumen.getFechaCreacion() != null ? resumen.getFechaCreacion().toLocalDate() : null;
    }

    /** Mejora 12: imagen de un ejercicio del catálogo (pública: la muestra el resumen del paciente). */
    @GetMapping("/catalogo/ejercicios/{id}/imagen")
    public ResponseEntity<byte[]> imagenEjercicio(@PathVariable Long id) {
        return multimedia.imagen(id)
                .map(imagen -> ResponseEntity.ok()
                        .contentType(MediaType.parseMediaType(imagen.tipo()))
                        // La URL lleva la versión de la imagen: se puede guardar en caché
                        .cacheControl(CacheControl.maxAge(Duration.ofDays(7)).cachePublic())
                        .body(imagen.contenido()))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/entrenamiento/resumen/{token}")
    public String verResumen(@PathVariable String token, Authentication authentication, Model model,
                             HttpServletResponse response) {
        Optional<ResumenResponse> resumen = consultar(token, authentication, "RESUMEN_CONSULTADO", model, response);
        if (resumen.isEmpty()) {
            return VISTA_ERROR;
        }
        model.addAttribute("resumen", resumen.get());
        model.addAttribute("medios", multimedia.deEjercicios(resumen.get().getListaEjercicios()));
        LocalDate inicio = inicio(resumen.get());
        if (inicio != null) {
            model.addAttribute("progreso", adherencia.progreso(resumen.get().getProcessInstanceId(), inicio,
                    resumen.get().getFrecuenciaSemanal(), resumen.get().getDuracionSemanas()));
            model.addAttribute("hoy", LocalDate.now(reloj).toString());
        }
        return "resumen_entrenamiento";
    }

    /** Mejora 13.7: mismo contenido en PDF generado en el servidor; los errores se muestran como en HTML. */
    @GetMapping("/entrenamiento/resumen/{token}/pdf")
    public String descargarPdf(@PathVariable String token, Authentication authentication, Model model,
                               HttpServletResponse response) throws IOException {
        Optional<ResumenResponse> resumen = consultar(token, authentication, "RESUMEN_PDF", model, response);
        if (resumen.isEmpty()) {
            return VISTA_ERROR;
        }
        byte[] pdf = resumenPdfService.generar(resumen.get());
        response.setContentType(MediaType.APPLICATION_PDF_VALUE);
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline()
                .filename("entrenamiento-v" + resumen.get().getVersion() + ".pdf").build().toString());
        response.setContentLength(pdf.length);
        response.getOutputStream().write(pdf);
        // Respuesta ya escrita (con HttpServletResponse como argumento, null indica que no hay vista)
        return null;
    }

    /** Resumen disponible o, si no, el modelo y el estado HTTP de la página de error (503, 404 o 410). */
    private Optional<ResumenResponse> consultar(String token, Authentication authentication, String accion,
                                                Model model, HttpServletResponse response) {
        ResumenApiClient.Consulta consulta;
        try {
            consulta = resumenApiClient.consultarResumen(token);
        } catch (ResumenApiException e) {
            log.warn("No se pudo consultar el resumen: {}", e.getMessage());
            response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
            model.addAttribute("titulo", "Resumen no disponible");
            model.addAttribute("mensaje", "El servicio de resúmenes no está disponible en este momento. "
                    + "Inténtalo de nuevo más tarde.");
            return Optional.empty();
        }
        ResumenResponse visto = consulta.resumen();
        auditoriaService.registrar(authentication != null ? authentication.getName() : AuditoriaService.PACIENTE,
                accion, "Resultado: " + consulta.estado() + (visto != null ? " (versión " + visto.getVersion() + ")" : ""),
                visto != null ? visto.getProcessInstanceId() : null);
        switch (consulta.estado()) {
            case NO_EXISTE -> {
                response.setStatus(HttpStatus.NOT_FOUND.value());
                model.addAttribute("titulo", "Resumen no encontrado");
                model.addAttribute("mensaje", "No existe ningún entrenamiento asociado a este enlace. "
                        + "Comprueba que la dirección es correcta.");
                return Optional.empty();
            }
            case NO_DISPONIBLE -> {
                response.setStatus(HttpStatus.GONE.value());
                model.addAttribute("titulo", "Enlace caducado o revocado");
                model.addAttribute("mensaje", "Este enlace ya no da acceso al entrenamiento. "
                        + "Pide al centro un enlace nuevo.");
                return Optional.empty();
            }
            default -> {
                return Optional.of(consulta.resumen());
            }
        }
    }
}

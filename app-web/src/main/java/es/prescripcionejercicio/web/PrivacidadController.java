package es.prescripcionejercicio.web;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import es.prescripcionejercicio.client.ResumenApiException;
import es.prescripcionejercicio.service.AuditoriaService;
import es.prescripcionejercicio.service.PrivacidadService;

/**
 * Derechos de los pacientes (RGPD), para ADMIN: buscar sus datos por email, descargarlos (acceso y portabilidad) y
 * suprimirlos. Siempre por POST, para que el email no quede en URLs, historiales ni logs; la auditoría guarda solo
 * un prefijo de su huella.
 */
@Controller
@RequestMapping("/admin/privacidad")
public class PrivacidadController {

    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
    private static final String VISTA = "admin_privacidad";

    private final PrivacidadService privacidad;
    private final AuditoriaService auditoria;
    private final ObjectMapper json;
    private final Clock reloj;

    public PrivacidadController(PrivacidadService privacidad, AuditoriaService auditoria, ObjectMapper json,
                                Clock reloj) {
        this.privacidad = privacidad;
        this.auditoria = auditoria;
        this.json = json;
        this.reloj = reloj;
    }

    @GetMapping
    public String formulario() {
        return VISTA;
    }

    @PostMapping("/consulta")
    public String consultar(@RequestParam String email, Authentication autenticacion, Model model) {
        String limpio = normalizar(email);
        if (!valido(limpio)) {
            model.addAttribute("error", "Escribe un email válido.");
            return VISTA;
        }
        PrivacidadService.DatosTitular datos = privacidad.consultar(limpio);
        auditoria.registrar(autenticacion.getName(), "CONSULTA_DATOS_PACIENTE", resumen(datos));
        model.addAttribute("email", limpio);
        model.addAttribute("datos", datos);
        model.addAttribute("notaDatosClinicos", PrivacidadService.NOTA_DATOS_CLINICOS);
        return VISTA;
    }

    @PostMapping("/exportacion")
    public ResponseEntity<byte[]> exportar(@RequestParam String email, Authentication autenticacion)
            throws JacksonException {
        String limpio = normalizar(email);
        if (!valido(limpio)) {
            return ResponseEntity.badRequest().build();
        }
        byte[] documento = json.writerWithDefaultPrettyPrinter().writeValueAsBytes(privacidad.exportar(limpio));
        auditoria.registrar(autenticacion.getName(), "EXPORTACION_DATOS_PACIENTE",
                "Titular " + privacidad.referencia(limpio));
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("datos-paciente-" + LocalDate.now(reloj) + ".json").build().toString())
                .body(documento);
    }

    @PostMapping("/supresion")
    public String suprimir(@RequestParam String email, @RequestParam(defaultValue = "false") boolean confirmacion,
                           Authentication autenticacion, RedirectAttributes redirectAttributes) {
        String limpio = normalizar(email);
        if (!valido(limpio) || !confirmacion) {
            redirectAttributes.addFlashAttribute("error",
                    "Para suprimir los datos hay que buscar al paciente y marcar la confirmación.");
            return "redirect:/admin/privacidad";
        }
        try {
            PrivacidadService.Supresion supresion = privacidad.suprimir(limpio);
            auditoria.registrar(autenticacion.getName(), "SUPRESION_DATOS_PACIENTE",
                    "Titular %s: %d notificaciones, %d resúmenes borrados, %d sesiones".formatted(supresion.referencia(),
                            supresion.notificaciones(), supresion.resumenes(), supresion.sesiones()));
            redirectAttributes.addFlashAttribute("mensaje", "Datos de contacto suprimidos: %d notificaciones y %d resúmenes."
                    .formatted(supresion.notificaciones(), supresion.resumenes())
                    + (supresion.sesiones() > 0 ? " También sus %d sesiones registradas.".formatted(supresion.sesiones()) : "")
                    + " Sus enlaces ya no funcionan. Las evaluaciones clínicas se conservan en KIE Server.");
        } catch (PrivacidadService.SupresionNoPermitida e) {
            auditoria.registrar(autenticacion.getName(), "SUPRESION_DATOS_RECHAZADA",
                    "Titular " + privacidad.referencia(limpio) + ": " + e.getMessage());
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/privacidad";
    }

    /** resumen-api caído al exportar: la descarga no se hace incompleta. */
    @ExceptionHandler(ResumenApiException.class)
    public String resumenApiNoResponde(RedirectAttributes redirectAttributes) {
        redirectAttributes.addFlashAttribute("error",
                "El servicio de resúmenes no responde: no se puede generar la descarga completa. Inténtalo más tarde.");
        return "redirect:/admin/privacidad";
    }

    /** Igual que la huella: sin espacios alrededor y en minúsculas. */
    private static String normalizar(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean valido(String email) {
        return email.length() <= 255 && EMAIL.matcher(email).matches();
    }

    private static String resumen(PrivacidadService.DatosTitular datos) {
        return "Titular %s: %d notificaciones, %s resúmenes, %d procesos".formatted(datos.referencia(),
                datos.notificaciones().size(),
                datos.resumenesDisponibles() ? String.valueOf(datos.resumenes().size()) : "? (resumen-api no responde)",
                datos.procesos().size());
    }
}

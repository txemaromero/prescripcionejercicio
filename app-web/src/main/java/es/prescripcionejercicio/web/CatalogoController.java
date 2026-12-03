package es.prescripcionejercicio.web;

import java.io.IOException;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import es.prescripcionejercicio.entity.Ejercicio;
import es.prescripcionejercicio.model.ReglasFormularios.DatosEjercicio;
import es.prescripcionejercicio.model.ReglasFormularios.DatosTipoEjercicio;
import es.prescripcionejercicio.service.AuditoriaService;
import es.prescripcionejercicio.service.CatalogoService;
import es.prescripcionejercicio.service.MultimediaEjercicios;

/** Mejora 13.7: administración del catálogo de ejercicios (solo ADMIN, por la regla de /admin/**). */
@Controller
@RequestMapping("/admin/catalogo")
public class CatalogoController {

    private static final String VOLVER = "redirect:/admin/catalogo";

    private final CatalogoService catalogoService;
    private final AuditoriaService auditoriaService;
    private final MultimediaEjercicios multimedia;

    public CatalogoController(CatalogoService catalogoService, AuditoriaService auditoriaService,
                              MultimediaEjercicios multimedia) {
        this.catalogoService = catalogoService;
        this.auditoriaService = auditoriaService;
        this.multimedia = multimedia;
    }

    @GetMapping
    public String catalogo(Model model) {
        List<Ejercicio> ejercicios = catalogoService.ejercicios();
        model.addAttribute("tipos", catalogoService.tipos());
        model.addAttribute("ejercicios", ejercicios);
        // Recuento por tipo calculado aquí (sin open-in-view, la plantilla no puede recorrer la relación)
        model.addAttribute("ejerciciosPorTipo", ejercicios.stream()
                .collect(Collectors.groupingBy(e -> e.getTipoEjercicio().getId(), Collectors.counting())));
        model.addAttribute("niveles", ejercicios.stream().map(Ejercicio::getNivel)
                .filter(n -> n != null && !n.isBlank()).distinct().sorted().toList());
        model.addAttribute("imagenMaxKb", multimedia.getMaximoKb());
        return "admin_catalogo";
    }

    /** Mejora 12: imagen del ejercicio (PNG, JPEG o WebP). */
    @PostMapping("/ejercicios/{id}/imagen")
    public String subirImagen(@PathVariable Long id, @RequestParam(name = "imagen", required = false) MultipartFile imagen,
                              Authentication authentication, RedirectAttributes redirectAttributes) throws IOException {
        CatalogoService.Resultado resultado = multimedia.guardarImagen(id,
                imagen == null || imagen.isEmpty() ? null : imagen.getBytes());
        if (resultado.error().isPresent()) {
            redirectAttributes.addFlashAttribute("error", resultado.error().get());
            return VOLVER + "#ejercicio-" + id;
        }
        auditoriaService.registrar(authentication.getName(), "CATALOGO_IMAGEN_CAMBIADA",
                "Ejercicio " + id + ": " + resultado.nombre());
        redirectAttributes.addFlashAttribute("mensaje", "Imagen de «" + resultado.nombre() + "» guardada.");
        return VOLVER + "#ejercicio-" + id;
    }

    @PostMapping("/ejercicios/{id}/imagen/borrar")
    public String borrarImagen(@PathVariable Long id, Authentication authentication,
                               RedirectAttributes redirectAttributes) {
        String nombre = multimedia.borrarImagen(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "El ejercicio no existe"));
        auditoriaService.registrar(authentication.getName(), "CATALOGO_IMAGEN_BORRADA", "Ejercicio " + id + ": " + nombre);
        redirectAttributes.addFlashAttribute("mensaje", "Imagen de «" + nombre + "» quitada.");
        return VOLVER + "#ejercicio-" + id;
    }

    /** Mejora 12: enlace https del vídeo del ejercicio (vacío lo quita). */
    @PostMapping("/ejercicios/{id}/video")
    public String guardarVideo(@PathVariable Long id, @RequestParam(required = false) String videoUrl,
                               Authentication authentication, RedirectAttributes redirectAttributes) {
        CatalogoService.Resultado resultado = multimedia.guardarVideo(id, videoUrl);
        if (resultado.error().isPresent()) {
            redirectAttributes.addFlashAttribute("error", resultado.error().get());
            return VOLVER + "#ejercicio-" + id;
        }
        auditoriaService.registrar(authentication.getName(), "CATALOGO_VIDEO_CAMBIADO",
                "Ejercicio " + id + ": " + resultado.nombre());
        redirectAttributes.addFlashAttribute("mensaje", "Vídeo de «" + resultado.nombre() + "» guardado.");
        return VOLVER + "#ejercicio-" + id;
    }

    @PostMapping("/ejercicios")
    public String crearEjercicio(@RequestParam(required = false) String nombre,
                                 @RequestParam(required = false) String descripcion,
                                 @RequestParam(required = false) String nivel,
                                 @RequestParam(required = false) String material,
                                 @RequestParam(required = false) Long tipoId,
                                 @RequestParam(defaultValue = "false") boolean activo,
                                 Authentication authentication, RedirectAttributes redirectAttributes) {
        DatosEjercicio datos = new DatosEjercicio(nombre, descripcion, nivel, material, tipoId, activo);
        CatalogoService.Resultado resultado = catalogoService.guardarEjercicio(null, datos);
        if (resultado.error().isPresent()) {
            redirectAttributes.addFlashAttribute("error", resultado.error().get());
            // Se conserva lo escrito en el formulario de alta
            redirectAttributes.addFlashAttribute("nuevoEjercicio", datos);
            return VOLVER + "#nuevo-ejercicio";
        }
        auditoriaService.registrar(authentication.getName(), "CATALOGO_EJERCICIO_CREADO", resultado.nombre());
        redirectAttributes.addFlashAttribute("mensaje", "Ejercicio «" + resultado.nombre() + "» añadido al catálogo.");
        return VOLVER;
    }

    @PostMapping("/ejercicios/{id}")
    public String modificarEjercicio(@PathVariable Long id,
                                     @RequestParam(required = false) String nombre,
                                     @RequestParam(required = false) String descripcion,
                                     @RequestParam(required = false) String nivel,
                                     @RequestParam(required = false) String material,
                                     @RequestParam(required = false) Long tipoId,
                                     @RequestParam(defaultValue = "false") boolean activo,
                                     Authentication authentication, RedirectAttributes redirectAttributes) {
        CatalogoService.Resultado resultado = catalogoService.guardarEjercicio(id,
                new DatosEjercicio(nombre, descripcion, nivel, material, tipoId, activo));
        if (resultado.error().isPresent()) {
            redirectAttributes.addFlashAttribute("error", resultado.error().get());
            return VOLVER + "#ejercicio-" + id;
        }
        auditoriaService.registrar(authentication.getName(), "CATALOGO_EJERCICIO_MODIFICADO",
                "Ejercicio " + id + ": " + resultado.nombre() + (activo ? "" : " (inactivo)"));
        redirectAttributes.addFlashAttribute("mensaje", "Ejercicio «" + resultado.nombre() + "» actualizado.");
        return VOLVER;
    }

    @PostMapping("/ejercicios/{id}/activo")
    public String cambiarActivo(@PathVariable Long id, @RequestParam boolean activo, Authentication authentication,
                                RedirectAttributes redirectAttributes) {
        String nombre = catalogoService.cambiarActivo(id, activo)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "El ejercicio no existe"));
        auditoriaService.registrar(authentication.getName(),
                activo ? "CATALOGO_EJERCICIO_ACTIVADO" : "CATALOGO_EJERCICIO_DESACTIVADO", nombre);
        redirectAttributes.addFlashAttribute("mensaje", activo
                ? "Ejercicio «" + nombre + "» activado: ya se puede seleccionar al diseñar entrenamientos."
                : "Ejercicio «" + nombre + "» desactivado: deja de ofrecerse en los nuevos entrenamientos.");
        return VOLVER;
    }

    @PostMapping("/tipos")
    public String crearTipo(@RequestParam(required = false) String nombre,
                            @RequestParam(required = false) String descripcion,
                            Authentication authentication, RedirectAttributes redirectAttributes) {
        CatalogoService.Resultado resultado = catalogoService.guardarTipo(null, new DatosTipoEjercicio(nombre, descripcion));
        if (resultado.error().isPresent()) {
            redirectAttributes.addFlashAttribute("error", resultado.error().get());
            return VOLVER + "#nuevo-tipo";
        }
        auditoriaService.registrar(authentication.getName(), "CATALOGO_TIPO_CREADO", resultado.nombre());
        redirectAttributes.addFlashAttribute("mensaje", "Tipo de ejercicio «" + resultado.nombre() + "» creado.");
        return VOLVER;
    }

    @PostMapping("/tipos/{id}")
    public String modificarTipo(@PathVariable Long id, @RequestParam(required = false) String nombre,
                                @RequestParam(required = false) String descripcion,
                                Authentication authentication, RedirectAttributes redirectAttributes) {
        CatalogoService.Resultado resultado = catalogoService.guardarTipo(id, new DatosTipoEjercicio(nombre, descripcion));
        if (resultado.error().isPresent()) {
            redirectAttributes.addFlashAttribute("error", resultado.error().get());
            return VOLVER + "#tipo-" + id;
        }
        auditoriaService.registrar(authentication.getName(), "CATALOGO_TIPO_MODIFICADO",
                "Tipo " + id + ": " + resultado.nombre());
        redirectAttributes.addFlashAttribute("mensaje", "Tipo de ejercicio «" + resultado.nombre() + "» actualizado.");
        return VOLVER;
    }
}

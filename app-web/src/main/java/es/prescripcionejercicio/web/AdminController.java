package es.prescripcionejercicio.web;

import org.springframework.beans.factory.annotation.Value;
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
import es.prescripcionejercicio.config.KeycloakProperties;
import es.prescripcionejercicio.config.SecurityConfig;
import es.prescripcionejercicio.entity.Usuario;
import es.prescripcionejercicio.service.AuditoriaService;
import es.prescripcionejercicio.service.UsuarioService;

/** Administración técnica (rol ADMIN, rutas /admin/**): usuarios, auditoría y revocación de enlaces. */
@Controller
public class AdminController {

    private static final String USUARIOS_EN_KEYCLOAK =
            "Los usuarios, sus contraseñas y sus roles se gestionan en Keycloak.";

    private final UsuarioService usuarioService;
    private final AuditoriaService auditoriaService;
    private final ResumenApiClient resumenApiClient;
    private final KeycloakProperties keycloak;
    private final boolean modoOidc;

    public AdminController(UsuarioService usuarioService, AuditoriaService auditoriaService,
                           ResumenApiClient resumenApiClient, KeycloakProperties keycloak,
                           @Value("${app.seguridad.modo:bd}") String modo) {
        this.usuarioService = usuarioService;
        this.auditoriaService = auditoriaService;
        this.resumenApiClient = resumenApiClient;
        this.keycloak = keycloak;
        this.modoOidc = SecurityConfig.MODO_OIDC.equals(modo);
    }

    @GetMapping("/admin/usuarios")
    public String usuarios(Model model) {
        if (modoOidc) {
            model.addAttribute("consolaUsuarios", keycloak.consolaUsuarios());
        } else {
            model.addAttribute("usuarios", usuarioService.listar());
        }
        return "admin_usuarios";
    }

    @PostMapping("/admin/usuarios/{id}/activo")
    public String cambiarActivo(@PathVariable Long id, @RequestParam boolean activo, Authentication authentication,
                                RedirectAttributes redirectAttributes) {
        if (modoOidc) {
            redirectAttributes.addFlashAttribute("error", USUARIOS_EN_KEYCLOAK);
            return "redirect:/admin/usuarios";
        }
        try {
            Usuario usuario = usuarioService.cambiarActivo(id, activo, authentication.getName());
            auditoriaService.registrar(authentication.getName(), activo ? "USUARIO_ACTIVADO" : "USUARIO_DESACTIVADO",
                    usuario.getUsername());
            redirectAttributes.addFlashAttribute("mensaje", "Usuario " + usuario.getUsername()
                    + (activo ? " activado." : " desactivado: ya no puede iniciar sesión."));
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/usuarios";
    }

    @PostMapping("/admin/usuarios/{id}/clave")
    public String cambiarClave(@PathVariable Long id, @RequestParam String clave, Authentication authentication,
                               RedirectAttributes redirectAttributes) {
        if (modoOidc) {
            redirectAttributes.addFlashAttribute("error", USUARIOS_EN_KEYCLOAK);
            return "redirect:/admin/usuarios";
        }
        try {
            Usuario usuario = usuarioService.cambiarClave(id, clave);
            auditoriaService.registrar(authentication.getName(), "USUARIO_CLAVE_CAMBIADA", usuario.getUsername());
            redirectAttributes.addFlashAttribute("mensaje", "Contraseña de " + usuario.getUsername() + " actualizada.");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/usuarios";
    }

    @GetMapping("/admin/auditoria")
    public String auditoria(@RequestParam(required = false) String usuario,
                            @RequestParam(required = false) String accion, Model model) {
        model.addAttribute("eventos", auditoriaService.ultimos(usuario, accion));
        model.addAttribute("filtroUsuario", usuario);
        model.addAttribute("filtroAccion", accion);
        return "admin_auditoria";
    }

    /** Revoca el enlace público de un resumen (deja de ser accesible para el paciente). */
    @PostMapping("/admin/resumenes/{token}/revocar")
    public String revocarResumen(@PathVariable String token, Authentication authentication,
                                 RedirectAttributes redirectAttributes) {
        try {
            if (resumenApiClient.revocarResumen(token)) {
                auditoriaService.registrar(authentication.getName(), "RESUMEN_REVOCADO", "Enlace de resumen revocado");
                redirectAttributes.addFlashAttribute("mensaje", "Enlace revocado: el paciente ya no puede consultarlo.");
            } else {
                redirectAttributes.addFlashAttribute("error", "No existe ningún resumen con ese enlace.");
            }
        } catch (ResumenApiException e) {
            redirectAttributes.addFlashAttribute("error", "No se pudo revocar: el servicio de resúmenes no responde.");
        }
        return "redirect:/admin";
    }
}

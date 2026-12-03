package es.prescripcionejercicio.web;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import es.prescripcionejercicio.service.IndicadoresService;

/** Mejora 14: panel de indicadores del proceso (solo ADMIN, por la regla de /admin/**). */
@Controller
public class IndicadoresController {

    private final IndicadoresService indicadores;

    public IndicadoresController(IndicadoresService indicadores) {
        this.indicadores = indicadores;
    }

    @GetMapping("/admin/indicadores")
    public String indicadores(Authentication authentication, Model model) {
        model.addAttribute("ind", indicadores.calcular(authentication.getName()));
        return "admin_indicadores";
    }
}

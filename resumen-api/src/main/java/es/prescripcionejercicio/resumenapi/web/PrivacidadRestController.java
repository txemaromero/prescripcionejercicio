package es.prescripcionejercicio.resumenapi.web;

import java.util.List;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import es.prescripcionejercicio.resumenapi.dto.ResumenTitular;
import es.prescripcionejercicio.resumenapi.dto.SolicitudTitular;
import es.prescripcionejercicio.resumenapi.dto.SupresionTitular;
import es.prescripcionejercicio.resumenapi.service.PrivacidadService;

/**
 * Derechos del paciente (RGPD), solo para app-web (clave de API): consulta de sus resúmenes y supresión. POST con
 * el email en el cuerpo para que no quede en URLs ni en logs de acceso.
 */
@RestController
@RequestMapping("/api/privacidad")
public class PrivacidadRestController {

    private final PrivacidadService service;

    public PrivacidadRestController(PrivacidadService service) {
        this.service = service;
    }

    @PostMapping("/consulta")
    public List<ResumenTitular> consultar(@Valid @RequestBody SolicitudTitular solicitud) {
        return service.consultar(solicitud.email());
    }

    @PostMapping("/supresion")
    public SupresionTitular suprimir(@Valid @RequestBody SolicitudTitular solicitud) {
        return new SupresionTitular(service.suprimir(solicitud.email()));
    }
}

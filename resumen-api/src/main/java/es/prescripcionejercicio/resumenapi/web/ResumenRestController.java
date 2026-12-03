package es.prescripcionejercicio.resumenapi.web;

import java.net.URI;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import es.prescripcionejercicio.resumenapi.dto.CrearResumenRequest;
import es.prescripcionejercicio.resumenapi.dto.ResumenResponse;
import es.prescripcionejercicio.resumenapi.service.ResumenEntrenamientoService;

/**
 * API de resúmenes: creación (201 + token), consulta por token (200 / 404 / 410 si el enlace caducó o se
 * revocó) y revocación (204). Protegida con la clave de API de ClaveApiFilter.
 */
@RestController
@RequestMapping("/api/resumenes")
public class ResumenRestController {

    private final ResumenEntrenamientoService service;

    public ResumenRestController(ResumenEntrenamientoService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<ResumenResponse> crear(@Valid @RequestBody CrearResumenRequest request) {
        ResumenResponse creado = service.crear(request);
        return ResponseEntity.created(URI.create("/api/resumenes/" + creado.tokenAcceso())).body(creado);
    }

    @GetMapping("/{token}")
    public ResumenResponse obtener(@PathVariable String token) {
        ResumenEntrenamientoService.Consulta consulta = service.consultar(token);
        return switch (consulta.estado()) {
            case DISPONIBLE -> consulta.resumen();
            case NO_DISPONIBLE -> throw new ResponseStatusException(HttpStatus.GONE, "Enlace caducado o revocado");
            case NO_EXISTE -> throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resumen no encontrado");
        };
    }

    @DeleteMapping("/{token}")
    public ResponseEntity<Void> revocar(@PathVariable String token) {
        if (!service.revocar(token)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resumen no encontrado");
        }
        return ResponseEntity.noContent().build();
    }
}

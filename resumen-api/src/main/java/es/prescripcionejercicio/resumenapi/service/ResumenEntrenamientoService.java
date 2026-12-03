package es.prescripcionejercicio.resumenapi.service;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.resumenapi.dto.CrearResumenRequest;
import es.prescripcionejercicio.resumenapi.dto.ResumenResponse;
import es.prescripcionejercicio.resumenapi.entity.ResumenEntrenamiento;
import es.prescripcionejercicio.resumenapi.repository.ResumenEntrenamientoRepository;

@Service
public class ResumenEntrenamientoService {

    /** Resultado de consultar un resumen por su token. */
    public enum Estado { DISPONIBLE, NO_EXISTE, NO_DISPONIBLE }

    public record Consulta(Estado estado, ResumenResponse resumen) {
    }

    private final ResumenEntrenamientoRepository repository;
    private final long diasValidez;

    public ResumenEntrenamientoService(ResumenEntrenamientoRepository repository,
                                       @Value("${resumen.token.dias:365}") long diasValidez) {
        this.repository = repository;
        this.diasValidez = diasValidez;
    }

    /**
     * Guarda el resumen con un token de acceso aleatorio (UUID), la fecha de creación, la de caducidad y la
     * siguiente versión de su instancia (1 en la primera publicación).
     */
    @Transactional
    public ResumenResponse crear(CrearResumenRequest request) {
        int version = repository.findByProcessInstanceIdOrderByFechaCreacionDescIdDesc(request.processInstanceId())
                .stream().mapToInt(ResumenEntrenamiento::getVersion).max().orElse(0) + 1;
        ResumenEntrenamiento resumen = new ResumenEntrenamiento();
        resumen.setVersion(version);
        resumen.setProcessInstanceId(request.processInstanceId());
        resumen.setNombrePaciente(request.nombrePaciente());
        resumen.setApellidosPaciente(request.apellidosPaciente());
        resumen.setEmailPaciente(request.emailPaciente());
        resumen.setNombrePlan(request.nombrePlan());
        resumen.setDuracionSemanas(request.duracionSemanas());
        resumen.setFrecuenciaSemanal(request.frecuenciaSemanal());
        resumen.setIndicacionesGenerales(request.indicacionesGenerales());
        resumen.setObservacionesEntrenador(request.observacionesEntrenador());
        resumen.setEjerciciosSeleccionados(request.ejerciciosSeleccionados());
        resumen.setTokenAcceso(UUID.randomUUID().toString());
        // Precisión de microsegundos (la de PostgreSQL): el 201 y el GET devuelven la misma fecha
        resumen.setFechaCreacion(LocalDateTime.now().truncatedTo(ChronoUnit.MICROS));
        resumen.setFechaExpiracion(resumen.getFechaCreacion().plusDays(diasValidez));
        return ResumenResponse.desde(repository.save(resumen));
    }

    @Transactional(readOnly = true)
    public Consulta consultar(String tokenAcceso) {
        Optional<ResumenEntrenamiento> resumen = repository.findByTokenAcceso(tokenAcceso);
        if (resumen.isEmpty()) {
            return new Consulta(Estado.NO_EXISTE, null);
        }
        LocalDateTime ahora = LocalDateTime.now();
        if (resumen.get().isNoDisponible(ahora)) {
            return new Consulta(Estado.NO_DISPONIBLE, null);
        }
        // Versión posterior que el paciente puede abrir (la más reciente sin revocar ni caducar)
        ResumenEntrenamiento posterior = repository
                .findByProcessInstanceIdOrderByFechaCreacionDescIdDesc(resumen.get().getProcessInstanceId()).stream()
                .filter(otra -> !otra.isNoDisponible(ahora))
                .findFirst()
                .filter(otra -> otra.getVersion() > resumen.get().getVersion())
                .orElse(null);
        return new Consulta(Estado.DISPONIBLE, ResumenResponse.desde(resumen.get(), posterior));
    }

    /** Revoca el enlace (idempotente); false si el token no existe. */
    @Transactional
    public boolean revocar(String tokenAcceso) {
        return repository.findByTokenAcceso(tokenAcceso).map(resumen -> {
            if (resumen.getFechaRevocacion() == null) {
                resumen.setFechaRevocacion(LocalDateTime.now());
            }
            return true;
        }).orElse(false);
    }
}

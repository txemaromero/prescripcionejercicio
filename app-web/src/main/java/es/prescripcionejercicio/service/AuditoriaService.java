package es.prescripcionejercicio.service;

import java.util.Collection;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.authentication.event.LogoutSuccessEvent;
import org.springframework.security.authorization.event.AuthorizationDeniedEvent;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import es.prescripcionejercicio.entity.EventoAuditoria;
import es.prescripcionejercicio.repository.EventoAuditoriaRepository;

/**
 * Auditoría de accesos y operaciones. Nunca guarda datos clínicos: solo usuario, acción e identificadores.
 * Un fallo al auditar no interrumpe la operación auditada.
 */
@Service
public class AuditoriaService {

    public static final String PACIENTE = "paciente";
    public static final String ANONIMO = "anónimo";

    private static final Logger log = LoggerFactory.getLogger(AuditoriaService.class);

    private final EventoAuditoriaRepository repository;
    private final MetricasProceso metricas;

    public AuditoriaService(EventoAuditoriaRepository repository, MetricasProceso metricas) {
        this.repository = repository;
        this.metricas = metricas;
    }

    public void registrar(String usuario, String accion, String detalle) {
        registrar(usuario, accion, detalle, null);
    }

    /** Evento sobre los datos de un paciente: queda enlazado a su proceso (registro de accesos por paciente). */
    public void registrar(String usuario, String accion, String detalle, Long processInstanceId) {
        try {
            String quien = usuario == null || usuario.isBlank() ? ANONIMO : usuario;
            repository.save(new EventoAuditoria(quien, accion, recortar(detalle), ipActual(), processInstanceId));
            metricas.evento(accion);
        } catch (RuntimeException e) {
            log.warn("No se pudo registrar el evento de auditoría {}: {}", accion, e.getMessage());
        }
    }

    /** Últimos accesos y operaciones sobre esos procesos (los de un paciente), el más reciente primero. */
    public List<EventoAuditoria> deProcesos(Collection<Long> processInstanceIds) {
        return processInstanceIds.isEmpty() ? List.of()
                : repository.findTop500ByProcessInstanceIdInOrderByFechaDescIdDesc(processInstanceIds);
    }

    /** Últimos 200 eventos, filtrados por usuario y por acción (vacío = sin filtro). */
    public List<EventoAuditoria> ultimos(String usuario, String accion) {
        boolean porUsuario = usuario != null && !usuario.isBlank();
        boolean porAccion = accion != null && !accion.isBlank();
        if (porUsuario && porAccion) {
            return repository.findTop200ByUsuarioAndAccionOrderByFechaDescIdDesc(usuario, accion);
        }
        if (porAccion) {
            return repository.findTop200ByAccionOrderByFechaDescIdDesc(accion);
        }
        return porUsuario ? repository.findTop200ByUsuarioOrderByFechaDescIdDesc(usuario)
                : repository.findTop200ByOrderByFechaDescIdDesc();
    }

    @EventListener
    public void loginCorrecto(AuthenticationSuccessEvent evento) {
        registrar(evento.getAuthentication().getName(), "LOGIN", "Inicio de sesión");
    }

    @EventListener
    public void loginFallido(AbstractAuthenticationFailureEvent evento) {
        registrar(String.valueOf(evento.getAuthentication().getPrincipal()), "LOGIN_FALLIDO",
                evento.getException().getClass().getSimpleName());
    }

    @EventListener
    public void logout(LogoutSuccessEvent evento) {
        registrar(evento.getAuthentication().getName(), "LOGOUT", "Cierre de sesión");
    }

    @EventListener
    public void accesoDenegado(AuthorizationDeniedEvent<?> evento) {
        Authentication autenticacion = evento.getAuthentication().get();
        if (autenticacion == null || !autenticacion.isAuthenticated()
                || "anonymousUser".equals(autenticacion.getPrincipal())) {
            return; // los anónimos se redirigen al login: no es una denegación relevante
        }
        HttpServletRequest peticion = peticionActual();
        registrar(autenticacion.getName(), "ACCESO_DENEGADO",
                peticion == null ? "" : peticion.getMethod() + " " + peticion.getRequestURI());
    }

    private static String recortar(String texto) {
        if (texto == null) {
            return null;
        }
        return texto.length() > 1000 ? texto.substring(0, 1000) : texto;
    }

    private static String ipActual() {
        HttpServletRequest peticion = peticionActual();
        return peticion == null ? null : peticion.getRemoteAddr();
    }

    private static HttpServletRequest peticionActual() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes atributos
                ? atributos.getRequest() : null;
    }
}

package es.prescripcionejercicio.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import es.prescripcionejercicio.client.ResumenApiClient;
import es.prescripcionejercicio.client.ResumenApiException;
import es.prescripcionejercicio.entity.EmailEnvio;
import es.prescripcionejercicio.entity.EventoAuditoria;
import es.prescripcionejercicio.entity.SesionEntrenamiento;
import es.prescripcionejercicio.model.ResumenTitular;
import es.prescripcionejercicio.repository.EmailEnvioRepository;
import es.prescripcionejercicio.repository.SesionEntrenamientoRepository;

/**
 * Derechos del paciente (RGPD) sobre los datos de contacto que guardan app-web (notificaciones) y resumen-api
 * (resúmenes publicados), localizados por la huella del email: acceso y portabilidad (exportación en JSON) y
 * supresión. Las evaluaciones clínicas de los procesos las conserva KIE Server (obligación legal de conservar la
 * historia clínica) y quedan fuera de la supresión.
 */
@Service
public class PrivacidadService {

    public static final String NOTA_DATOS_CLINICOS = "Las evaluaciones y seguimientos clínicos de estos procesos los"
            + " conserva KIE Server como parte de la historia clínica, que hay que guardar durante el plazo legal; no"
            + " se borran con la supresión. Pueden consultarse en KIE Server con el número de cada proceso.";

    /** Notificación de un paciente, descifrada y sin el token del enlace (es una credencial). */
    public record NotificacionTitular(Long id, Long processInstanceId, String tipo, String nombre, String apellidos,
            String email, String estadoEnvio, String estadoRespuesta, LocalDateTime fechaCreacion,
            LocalDateTime fechaEnvio, LocalDateTime fechaRespuesta, LocalDateTime fechaCita, String observacionesCita) {

        static NotificacionTitular desde(EmailEnvio e) {
            return new NotificacionTitular(e.getId(), e.getProcessInstanceId(), e.getTipo().name(),
                    e.getNombrePaciente(), e.getApellidosPaciente(), e.getEmailDestino(), e.getEstadoEnvio().name(),
                    e.getEstadoRespuesta().name(), e.getFechaCreacion(), e.getFechaEnvio(), e.getFechaRespuesta(),
                    e.getFechaCita(), e.getObservacionesCita());
        }
    }

    public record ProcesoTitular(Long id, EstadoProcesos.Estado estado) {
    }

    /** Acceso u operación registrado sobre uno de sus procesos (registro de accesos por paciente). */
    public record AccesoTitular(LocalDateTime fecha, String usuario, String accion, String detalle,
                                Long processInstanceId) {

        static AccesoTitular desde(EventoAuditoria e) {
            return new AccesoTitular(e.getFecha(), e.getUsuario(), e.getAccion(), e.getDetalle(),
                    e.getProcessInstanceId());
        }
    }

    /** Mejora 13: sesión de entrenamiento registrada por el paciente. */
    public record SesionTitular(Long processInstanceId, LocalDate fecha, int dolor, int esfuerzo, String comentario,
                                LocalDateTime fechaRegistro) {

        static SesionTitular desde(SesionEntrenamiento s) {
            return new SesionTitular(s.getProcessInstanceId(), s.getFecha(), s.getDolor(), s.getEsfuerzo(),
                    s.getComentario(), s.getFechaRegistro());
        }
    }

    /** Lo que se sabe de un paciente; resumenes es null si resumen-api no respondió. */
    public record DatosTitular(String huella, List<NotificacionTitular> notificaciones, List<ResumenTitular> resumenes,
                               List<ProcesoTitular> procesos, List<AccesoTitular> accesos,
                               List<SesionTitular> sesiones) {

        public boolean resumenesDisponibles() {
            return resumenes != null;
        }

        public boolean vacio() {
            return notificaciones.isEmpty() && (resumenes == null || resumenes.isEmpty());
        }

        public List<Long> procesosEnCurso() {
            return procesos.stream().filter(p -> p.estado() == EstadoProcesos.Estado.EN_CURSO)
                    .map(ProcesoTitular::id).toList();
        }

        public boolean procesosSinComprobar() {
            return procesos.stream().anyMatch(p -> p.estado().desconocido());
        }

        /** Prefijo de la huella para la auditoría (nunca el email). */
        public String referencia() {
            return prefijo(huella);
        }
    }

    public record Supresion(String referencia, int notificaciones, int resumenes, int sesiones) {
    }

    /** La supresión no se puede hacer ahora (procesos en curso, KIE Server o resumen-api sin responder). */
    public static class SupresionNoPermitida extends RuntimeException {
        public SupresionNoPermitida(String mensaje) {
            super(mensaje);
        }
    }

    private final EmailEnvioRepository notificaciones;
    private final ResumenApiClient resumenApi;
    private final EstadoProcesos estadoProcesos;
    private final SesionEntrenamientoRepository sesiones;
    private final AuditoriaService auditoria;
    private final Cifrador cifrador;
    private final Clock reloj;

    public PrivacidadService(EmailEnvioRepository notificaciones, ResumenApiClient resumenApi,
                             EstadoProcesos estadoProcesos, SesionEntrenamientoRepository sesiones,
                             AuditoriaService auditoria, Cifrador cifrador, Clock reloj) {
        this.notificaciones = notificaciones;
        this.resumenApi = resumenApi;
        this.estadoProcesos = estadoProcesos;
        this.sesiones = sesiones;
        this.auditoria = auditoria;
        this.cifrador = cifrador;
        this.reloj = reloj;
    }

    /** Referencia del paciente para la auditoría: prefijo de la huella de su email. */
    public String referencia(String email) {
        return prefijo(cifrador.huella(email));
    }

    private static String prefijo(String huella) {
        return huella == null ? "-" : huella.substring(0, Math.min(12, huella.length()));
    }

    /** Datos del paciente; si resumen-api no responde, se devuelven sin sus resúmenes (resumenes = null). */
    public DatosTitular consultar(String email) {
        List<ResumenTitular> resumenes;
        try {
            resumenes = resumenApi.consultarTitular(email);
        } catch (ResumenApiException e) {
            resumenes = null;
        }
        return datos(email, resumenes);
    }

    /** Derecho de acceso y portabilidad: todos sus datos en un documento JSON (exige que resumen-api responda). */
    public Map<String, Object> exportar(String email) {
        DatosTitular datos = datos(email, resumenApi.consultarTitular(email));
        Map<String, Object> documento = new LinkedHashMap<>();
        documento.put("fechaExportacion", LocalDateTime.now(reloj));
        documento.put("notificaciones", datos.notificaciones());
        documento.put("resumenes", datos.resumenes());
        documento.put("procesos", datos.procesos().stream()
                .map(p -> Map.of("id", p.id(), "estado", p.estado().getTexto())).toList());
        documento.put("accesos", datos.accesos());
        documento.put("sesiones", datos.sesiones());
        documento.put("datosClinicos", NOTA_DATOS_CLINICOS);
        return documento;
    }

    /**
     * Derecho de supresión: borra sus notificaciones y sus resúmenes publicados (sus enlaces dejan de funcionar).
     * Solo si todos sus procesos han terminado: mientras alguno siga en curso, sus datos de contacto son necesarios
     * para la atención (citas, resumen del entrenamiento).
     */
    public Supresion suprimir(String email) {
        DatosTitular datos;
        try {
            datos = datos(email, resumenApi.consultarTitular(email));
        } catch (ResumenApiException e) {
            throw new SupresionNoPermitida("El servicio de resúmenes no responde: no se ha borrado nada.");
        }
        if (!datos.procesosEnCurso().isEmpty()) {
            throw new SupresionNoPermitida("El paciente tiene procesos en curso (" + datos.procesosEnCurso().stream()
                    .map(String::valueOf).collect(Collectors.joining(", ")) + "): sus datos de contacto siguen"
                    + " siendo necesarios hasta que terminen. No se ha borrado nada.");
        }
        if (datos.procesosSinComprobar()) {
            throw new SupresionNoPermitida("No se ha podido comprobar en KIE Server que sus procesos hayan terminado:"
                    + " no se ha borrado nada. Inténtalo más tarde.");
        }
        int resumenes;
        try {
            resumenes = datos.resumenes().isEmpty() ? 0 : resumenApi.suprimirTitular(email);
        } catch (ResumenApiException e) {
            throw new SupresionNoPermitida("El servicio de resúmenes no responde: no se ha borrado nada.");
        }
        int borradas = notificaciones.borrarPorHuella(datos.huella());
        List<Long> instancias = datos.procesos().stream().map(ProcesoTitular::id).toList();
        int sesionesBorradas = instancias.isEmpty() ? 0 : sesiones.borrarDeInstancias(instancias);
        return new Supresion(datos.referencia(), borradas, resumenes, sesionesBorradas);
    }

    private DatosTitular datos(String email, List<ResumenTitular> resumenes) {
        String huella = cifrador.huella(email);
        List<NotificacionTitular> propias = notificaciones.findByEmailHashOrderByFechaCreacionAscIdAsc(huella).stream()
                .map(NotificacionTitular::desde)
                .toList();
        TreeSet<Long> instancias = new TreeSet<>();
        propias.forEach(n -> instancias.add(n.processInstanceId()));
        if (resumenes != null) {
            resumenes.forEach(r -> instancias.add(r.processInstanceId()));
        }
        List<ProcesoTitular> procesos = instancias.stream()
                .map(id -> new ProcesoTitular(id, estadoProcesos.de(id)))
                .toList();
        List<AccesoTitular> accesos = auditoria.deProcesos(instancias).stream().map(AccesoTitular::desde).toList();
        List<SesionTitular> registradas = instancias.isEmpty() ? List.of()
                : sesiones.findByProcessInstanceIdInOrderByFechaAsc(instancias).stream().map(SesionTitular::desde).toList();
        return new DatosTitular(huella, propias, resumenes, procesos, accesos, registradas);
    }
}

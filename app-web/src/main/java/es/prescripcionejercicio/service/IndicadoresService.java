package es.prescripcionejercicio.service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.entity.EstadoRespuesta;
import es.prescripcionejercicio.kie.ClienteKie;
import es.prescripcionejercicio.kie.InstanciaProceso;
import es.prescripcionejercicio.kie.ResumenTarea;
import es.prescripcionejercicio.model.TipoTarea;
import es.prescripcionejercicio.repository.EmailEnvioRepository;
import es.prescripcionejercicio.repository.SesionEntrenamientoRepository;

/**
 * Mejora 14: indicadores del proceso para el administrador. De KIE Server: casos abiertos, tareas pendientes por
 * tipo (antigüedad y vencidas) y tiempo medio de cada tarea, con una consulta avanzada sobre su histórico de tareas
 * (AuditTaskImpl). De app-web: estado de las citas y sesiones registradas por los pacientes.
 */
@Service
public class IndicadoresService {

    static final String CONSULTA = "prescripcion-tiempos-tareas";
    /** SQL de la base de datos de KIE Server (H2 en la imagen jbpm-server-full). */
    static final String SQL = "select name as tarea, count(*) as completadas, "
            + "avg(cast(datediff('MILLISECOND', createdOn, lastModificationDate) as double)) as milisegundos "
            + "from AuditTaskImpl where status = 'Completed' group by name";
    private static final List<String> PENDIENTES = List.of("Ready", "Reserved", "InProgress");
    private static final int MAXIMO = 1000;
    private static final int DIAS_CITAS = 90;
    private static final int DIAS_SESIONES = 30;
    /** Los seguimientos esperan semanas por diseño: no cuentan como vencidos (igual que en el BPMN). */
    private static final Set<String> SIN_PLAZO = Set.of(TipoTarea.SEGUIMIENTO_FISIO.getNombreVisible(),
            TipoTarea.SEGUIMIENTO_MEDICO.getNombreVisible());

    private static final Logger log = LoggerFactory.getLogger(IndicadoresService.class);

    public record TareasPendientes(String nombre, int pendientes, long diasMasAntigua, int vencidas) {
    }

    public record TiempoTarea(String nombre, long completadas, String tiempoMedio) {
    }

    public record Cifra(String etiqueta, long valor) {
    }

    /** Valores null: la fuente (KIE Server) no respondió. */
    public record Indicadores(Integer casosAbiertos, List<TareasPendientes> pendientes, List<TiempoTarea> tiempos,
                              List<Cifra> citas, long sesiones, int diasCitas, int diasSesiones, String plazoVencida) {
    }

    private final ClienteKie kie;
    private final EmailEnvioRepository notificaciones;
    private final SesionEntrenamientoRepository sesiones;
    private final Clock reloj;
    private final Duration plazoVencida;
    private final AtomicBoolean consultaRegistrada = new AtomicBoolean();

    public IndicadoresService(ClienteKie kie, EmailEnvioRepository notificaciones, SesionEntrenamientoRepository sesiones, Clock reloj,
                              @Value("${app.indicadores.plazo-vencida:P5D}") String plazoVencida) {
        this.kie = kie;
        this.notificaciones = notificaciones;
        this.sesiones = sesiones;
        this.reloj = reloj;
        this.plazoVencida = Duration.parse(plazoVencida);
    }

    /** Indicadores vistos por el administrador (actor: las tareas pendientes son las suyas, que son todas). */
    @Transactional(readOnly = true)
    public Indicadores calcular(String actor) {
        LocalDateTime ahora = LocalDateTime.now(reloj);
        Map<EstadoRespuesta, Long> citas = new EnumMap<>(EstadoRespuesta.class);
        for (EstadoRespuesta estado : EstadoRespuesta.values()) {
            citas.put(estado, 0L);
        }
        LocalDateTime desde = ahora.minusDays(DIAS_CITAS);
        for (Object[] fila : notificaciones.citasPorRespuestaDesde(desde)) {
            citas.put((EstadoRespuesta) fila[0], ((Number) fila[1]).longValue());
        }
        List<Cifra> cifras = List.of(
                new Cifra("Pendientes de respuesta", citas.get(EstadoRespuesta.PENDIENTE_RESPUESTA)),
                new Cifra("Confirmadas", citas.get(EstadoRespuesta.CONFIRMADO)),
                new Cifra("Piden otra fecha", citas.get(EstadoRespuesta.SOLICITA_NUEVA_CITA)),
                new Cifra("Canceladas por el paciente", citas.get(EstadoRespuesta.CANCELADA)),
                new Cifra("El paciente no acudió", citas.get(EstadoRespuesta.NO_ACUDIO)),
                new Cifra("Propuestas sustituidas por otra", notificaciones.citasSustituidasDesde(desde)),
                new Cifra("Recordatorios enviados", notificaciones.recordatoriosDesde(desde)));
        return new Indicadores(casosAbiertos(), pendientes(actor, ahora), tiempos(), cifras,
                sesiones.countByFechaRegistroGreaterThanEqual(ahora.minusDays(DIAS_SESIONES)),
                DIAS_CITAS, DIAS_SESIONES, formatear(plazoVencida));
    }

    private Integer casosAbiertos() {
        try {
            return kie.instanciasPorEstado(List.of(InstanciaProceso.ACTIVA), 0, MAXIMO).size();
        } catch (RuntimeException e) {
            log.warn("Indicadores: KIE Server no informó de los casos abiertos: {}", e.getMessage());
            return null;
        }
    }

    private List<TareasPendientes> pendientes(String actor, LocalDateTime ahora) {
        List<ResumenTarea> lista;
        try {
            lista = kie.tareasPotenciales(actor, PENDIENTES, 0, MAXIMO);
        } catch (RuntimeException e) {
            log.warn("Indicadores: KIE Server no informó de las tareas pendientes: {}", e.getMessage());
            return null;
        }
        Map<String, List<ResumenTarea>> porNombre = new TreeMap<>();
        for (ResumenTarea tarea : lista) {
            porNombre.computeIfAbsent(tarea.nombre(), n -> new ArrayList<>()).add(tarea);
        }
        List<TareasPendientes> resultado = new ArrayList<>();
        porNombre.forEach((nombre, grupo) -> {
            long dias = grupo.stream().map(ResumenTarea::creada).filter(f -> f != null)
                    .mapToLong(f -> Duration.between(f, ahora).toDays()).max().orElse(0);
            int vencidas = SIN_PLAZO.contains(nombre) ? 0 : (int) grupo.stream()
                    .filter(t -> t.creada() != null && t.creada().plus(plazoVencida).isBefore(ahora))
                    .count();
            resultado.add(new TareasPendientes(nombre, grupo.size(), dias, vencidas));
        });
        resultado.sort(Comparator.comparing(TareasPendientes::vencidas).reversed()
                .thenComparing(TareasPendientes::nombre));
        return resultado;
    }

    /** Consulta avanzada de KIE Server (se registra la primera vez); null si no está disponible. */
    private List<TiempoTarea> tiempos() {
        try {
            if (!consultaRegistrada.get()) {
                kie.registrarConsulta(CONSULTA, "${org.kie.server.persistence.ds}", SQL);
                consultaRegistrada.set(true);
            }
            List<TiempoTarea> resultado = new ArrayList<>();
            for (List<Object> valores : kie.consultar(CONSULTA, 0, 200)) {
                long completadas = ((Number) valores.get(1)).longValue();
                Number media = (Number) valores.get(2);
                resultado.add(new TiempoTarea(String.valueOf(valores.get(0)), completadas,
                        media == null ? "—" : formatear(Duration.ofMillis(media.longValue()))));
            }
            resultado.sort(Comparator.comparing(TiempoTarea::nombre));
            return resultado;
        } catch (RuntimeException e) {
            consultaRegistrada.set(false);
            log.warn("Indicadores: consulta avanzada de KIE Server no disponible: {}", e.getMessage());
            return null;
        }
    }

    /** «3 d 4 h», «2 h 5 min», «45 s». */
    static String formatear(Duration duracion) {
        long segundos = Math.max(0, duracion.getSeconds());
        long dias = segundos / 86_400;
        long horas = segundos % 86_400 / 3_600;
        long minutos = segundos % 3_600 / 60;
        if (dias > 0) {
            return dias + " d" + (horas > 0 ? " " + horas + " h" : "");
        }
        if (horas > 0) {
            return horas + " h" + (minutos > 0 ? " " + minutos + " min" : "");
        }
        return minutos > 0 ? minutos + " min" : segundos + " s";
    }

}

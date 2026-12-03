package es.prescripcionejercicio.kie;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriBuilder;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Mejora 15: cliente REST propio de KIE Server 7.x (sustituye a kie-server-client, que necesitaba las API javax.* y
 * frenaba la actualización de Spring Boot). Solo las operaciones que usa app-web, sobre el API REST en JSON:
 * <ul>
 * <li>Los objetos del modelo del proceso (es.prescripcionejercicio.*) se envían envueltos con su clase,
 * {"es.prescripcionejercicio.EvaluacionMedica": {...}}, para que KIE Server los guarde tipados; al leerlos llegan
 * igual (también los enums anidados) y los convierte {@link es.prescripcionejercicio.model.VariablesProceso}.</li>
 * <li>Las fechas llegan como {"java.util.Date": milisegundos}.</li>
 * <li>El usuario de cada operación va en el parámetro user (modo bd: KIE Server lo acepta con bypass.auth.user;
 * modo oidc lo ignora y usa la identidad del token, que pone la autorización de cada petición).</li>
 * </ul>
 * Cualquier respuesta que no sea 2xx, o la falta de conexión, se convierte en {@link KieException}.
 */
public class ClienteKie {

    private static final String PAQUETE_MODELO = "es.prescripcionejercicio.";

    private final RestClient rest;
    private final ObjectMapper json;
    private final String contenedor;
    private final String proceso;

    public ClienteKie(RestClient rest, ObjectMapper json, String contenedor, String proceso) {
        this.rest = rest;
        this.json = json;
        this.contenedor = contenedor;
        this.proceso = proceso;
    }

    // ------------------------------------------------------------------ procesos

    /** Inicia una instancia del proceso sin variables (las tareas de script fijan los valores por defecto). */
    public Long iniciarProceso() {
        return leer(HttpMethod.POST, u -> u.path("/containers/{c}/processes/{p}/instances").build(contenedor, proceso),
                "{}").asLong();
    }

    public void enviarSenal(Long processInstanceId, String senal) {
        enviar(HttpMethod.POST, u -> u.path("/containers/{c}/processes/instances/{pid}/signal/{s}")
                .build(contenedor, processInstanceId, senal), "");
    }

    /** Variables de la instancia tal como las devuelve KIE Server (objetos del modelo envueltos con su clase). */
    public Map<String, Object> variables(Long processInstanceId) {
        JsonNode nodo = leer(HttpMethod.GET, u -> u.path("/containers/{c}/processes/instances/{pid}/variables")
                .build(contenedor, processInstanceId), null);
        return json.convertValue(nodo, new TypeReference<LinkedHashMap<String, Object>>() {
        });
    }

    public Object variable(Long processInstanceId, String nombre) {
        JsonNode nodo = leer(HttpMethod.GET, u -> u.path("/containers/{c}/processes/instances/{pid}/variable/{v}")
                .build(contenedor, processInstanceId, nombre), null);
        return json.convertValue(nodo, Object.class);
    }

    /** Instancia por su id; KieException 404 si KIE Server no la conoce. */
    public InstanciaProceso instancia(Long processInstanceId) {
        return instanciaDe(leer(HttpMethod.GET, u -> u.path("/queries/processes/instances/{pid}")
                .build(processInstanceId), null));
    }

    public List<InstanciaProceso> instanciasPorEstado(List<Integer> estados, int pagina, int tamano) {
        JsonNode nodo = leer(HttpMethod.GET, u -> conEstados(u.path("/queries/processes/instances"), estados)
                .queryParam("page", pagina).queryParam("pageSize", tamano).build(), null);
        List<InstanciaProceso> instancias = new ArrayList<>();
        nodo.path("process-instance").forEach(i -> instancias.add(instanciaDe(i)));
        return instancias;
    }

    // ------------------------------------------------------------------ tareas

    /** Tareas de las que el usuario es propietario potencial (todas las de su bandeja). */
    public List<ResumenTarea> tareasPotenciales(String usuario, int pagina, int tamano) {
        return tareasPotenciales(usuario, List.of(), pagina, tamano);
    }

    public List<ResumenTarea> tareasPotenciales(String usuario, List<String> estados, int pagina, int tamano) {
        return resumenes(leer(HttpMethod.GET, u -> conEstados(u.path("/queries/tasks/instances/pot-owners")
                .queryParam("user", usuario), estados)
                .queryParam("page", pagina).queryParam("pageSize", tamano).build(), null));
    }

    public List<ResumenTarea> tareasDeInstancia(Long processInstanceId, List<String> estados, int pagina, int tamano) {
        return resumenes(leer(HttpMethod.GET, u -> conEstados(u.path("/queries/tasks/instances/process/{pid}"), estados)
                .queryParam("page", pagina).queryParam("pageSize", tamano).build(processInstanceId), null));
    }

    /** Tarea con sus propietarios potenciales; KieException 404 si no existe. */
    public Tarea tarea(Long id) {
        JsonNode t = leer(HttpMethod.GET, u -> u.path("/containers/{c}/tasks/{id}")
                .queryParam("withInputData", false).queryParam("withOutputData", false)
                .queryParam("withAssignments", true).build(contenedor, id), null);
        List<String> potenciales = new ArrayList<>();
        t.path("task-pot-owners").forEach(p -> potenciales.add(p.asString()));
        return new Tarea(t.path("task-id").asLong(), texto(t, "task-name"), texto(t, "task-form"),
                texto(t, "task-status"), t.path("task-process-instance-id").asLong(), texto(t, "task-actual-owner"),
                potenciales);
    }

    public void reclamar(Long id, String usuario) {
        cambiarEstado(id, "claimed", usuario, "");
    }

    public void iniciar(Long id, String usuario) {
        cambiarEstado(id, "started", usuario, "");
    }

    /** Completa la tarea con sus variables de salida (los objetos del modelo, envueltos con su clase). */
    public void completar(Long id, String usuario, Map<String, Object> salida) {
        ObjectNode cuerpo = json.createObjectNode();
        salida.forEach((nombre, valor) -> cuerpo.set(nombre, envolver(valor)));
        cambiarEstado(id, "completed", usuario, escribir(cuerpo));
    }

    private void cambiarEstado(Long id, String estado, String usuario, String cuerpo) {
        enviar(HttpMethod.PUT, u -> u.path("/containers/{c}/tasks/{id}/states/{e}").queryParam("user", usuario)
                .build(contenedor, id, estado), cuerpo);
    }

    // ------------------------------------------------------------------ consultas avanzadas y servidor

    /** Registra (o sustituye) una consulta avanzada sobre la base de datos de KIE Server. */
    public void registrarConsulta(String nombre, String fuente, String sql) {
        ObjectNode definicion = json.createObjectNode()
                .put("query-name", nombre).put("query-source", fuente)
                .put("query-expression", sql).put("query-target", "CUSTOM");
        enviar(HttpMethod.PUT, u -> u.path("/queries/definitions/{n}").build(nombre), escribir(definicion));
    }

    /** Filas de la consulta avanzada (mapeador RawList: cada fila, la lista de sus columnas). */
    public List<List<Object>> consultar(String nombre, int pagina, int tamano) {
        JsonNode nodo = leer(HttpMethod.GET, u -> u.path("/queries/definitions/{n}/data")
                .queryParam("mapper", "RawList").queryParam("page", pagina).queryParam("pageSize", tamano)
                .build(nombre), null);
        return json.convertValue(nodo, new TypeReference<List<List<Object>>>() {
        });
    }

    /** Estado del contenedor del kjar (STARTED si está desplegado y arrancado). */
    public EstadoContenedor estadoContenedor() {
        JsonNode r = leer(HttpMethod.GET, u -> u.path("/containers/{c}").build(contenedor), null);
        JsonNode resultado = r.path("result").path("kie-container");
        return new EstadoContenedor("SUCCESS".equals(r.path("type").asString()),
                resultado.isMissingNode() ? null : texto(resultado, "status"), texto(r, "msg"));
    }

    public String getContenedor() {
        return contenedor;
    }

    public record EstadoContenedor(boolean correcto, String estado, String mensaje) {

        public boolean arrancado() {
            return correcto && "STARTED".equals(estado);
        }
    }

    // ------------------------------------------------------------------ JSON y HTTP

    /** Filtro por estados; sin estados no se añade (un «status» vacío filtraría por el estado ""). */
    private static UriBuilder conEstados(UriBuilder uri, List<?> estados) {
        return estados.isEmpty() ? uri : uri.queryParam("status", estados.toArray());
    }

    /** Envuelve los objetos del modelo con su clase; el resto de valores van tal cual. */
    private JsonNode envolver(Object valor) {
        JsonNode nodo = json.valueToTree(valor);
        if (valor != null && !valor.getClass().isEnum() && valor.getClass().getName().startsWith(PAQUETE_MODELO)) {
            return json.createObjectNode().set(valor.getClass().getName(), nodo);
        }
        return nodo;
    }

    private List<ResumenTarea> resumenes(JsonNode nodo) {
        List<ResumenTarea> tareas = new ArrayList<>();
        nodo.path("task-summary").forEach(t -> tareas.add(new ResumenTarea(t.path("task-id").asLong(),
                texto(t, "task-name"), texto(t, "task-status"), t.path("task-proc-inst-id").asLong(),
                fecha(t.path("task-created-on")), texto(t, "task-actual-owner"))));
        return tareas;
    }

    private static InstanciaProceso instanciaDe(JsonNode i) {
        return new InstanciaProceso(i.path("process-instance-id").asLong(),
                i.hasNonNull("process-instance-state") ? i.path("process-instance-state").asInt() : null);
    }

    /** Texto del campo; null si falta, es null o está vacío (KIE Server usa "" para «sin propietario»). */
    private static String texto(JsonNode nodo, String campo) {
        JsonNode valor = nodo.path(campo);
        return valor.isMissingNode() || valor.isNull() || valor.asString().isEmpty() ? null : valor.asString();
    }

    /** {"java.util.Date": milisegundos} (o los milisegundos directamente) en hora local. */
    private static LocalDateTime fecha(JsonNode nodo) {
        JsonNode milisegundos = nodo.has("java.util.Date") ? nodo.get("java.util.Date") : nodo;
        return milisegundos.isNumber()
                ? LocalDateTime.ofInstant(Instant.ofEpochMilli(milisegundos.asLong()), ZoneId.systemDefault()) : null;
    }

    private String escribir(JsonNode nodo) {
        try {
            return json.writeValueAsString(nodo);
        } catch (JacksonException e) {
            throw new IllegalStateException("No se pudo escribir el JSON para KIE Server", e);
        }
    }

    private JsonNode leer(HttpMethod metodo, Function<UriBuilder, URI> uri, String cuerpo) {
        String respuesta = enviar(metodo, uri, cuerpo);
        try {
            return respuesta == null || respuesta.isBlank() ? json.nullNode() : json.readTree(respuesta);
        } catch (JacksonException e) {
            throw new KieException("Respuesta de KIE Server ilegible: " + e.getOriginalMessage(), 200);
        }
    }

    /** Ejecuta la petición y devuelve el cuerpo de la respuesta 2xx. */
    private String enviar(HttpMethod metodo, Function<UriBuilder, URI> uri, String cuerpo) {
        try {
            RestClient.RequestBodySpec peticion = rest.method(metodo).uri(uri)
                    .accept(MediaType.APPLICATION_JSON).contentType(MediaType.APPLICATION_JSON);
            if (cuerpo != null) {
                peticion.body(cuerpo);
            }
            return peticion.exchange((solicitud, respuesta) -> {
                String texto = new String(respuesta.getBody().readAllBytes(), StandardCharsets.UTF_8);
                if (!respuesta.getStatusCode().is2xxSuccessful()) {
                    throw new KieException("KIE Server respondió " + respuesta.getStatusCode().value() + " en "
                            + metodo + " " + solicitud.getURI().getPath() + ": " + texto.strip(),
                            respuesta.getStatusCode().value());
                }
                return texto;
            });
        } catch (RestClientException e) {
            throw new KieException("No se pudo contactar con KIE Server: " + e.getMessage(), e);
        }
    }
}

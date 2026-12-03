package es.prescripcionejercicio.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import es.prescripcionejercicio.DatosPrueba;
import es.prescripcionejercicio.EvaluacionMedica;
import es.prescripcionejercicio.NivelActividad;
import es.prescripcionejercicio.ObjetivoPrincipal;
import es.prescripcionejercicio.ReprogramacionCita;
import es.prescripcionejercicio.kie.ClienteKie;
import es.prescripcionejercicio.kie.InstanciaProceso;
import es.prescripcionejercicio.kie.KieException;
import es.prescripcionejercicio.kie.ResumenTarea;
import es.prescripcionejercicio.kie.Tarea;
import es.prescripcionejercicio.model.VariablesProceso;
import es.prescripcionejercicio.service.ReprogramacionService;

/**
 * Mejora 15: cliente REST propio de KIE Server frente a un servidor simulado que responde con respuestas capturadas
 * de un KIE Server 7.x real (src/test/resources/kie/*.json).
 */
class ClienteKieTest {

    private static final String CONTAINER = "exercise-prescription_1.0.0-SNAPSHOT";
    private static final String PROCESO = "exercise-prescription.PrescripcionEjercicio";
    private static final String BASE = "/kie-server/services/rest/server";

    private static HttpServer servidor;
    private static final List<Peticion> peticiones = new CopyOnWriteArrayList<>();
    private static final Map<String, Respuesta> respuestas = new HashMap<>();

    private final ObjectMapper json = new ObjectMapper();
    private ClienteKie cliente;

    record Peticion(String metodo, String ruta, String consulta, String cuerpo, String autorizacion) {
    }

    record Respuesta(int estado, String cuerpo) {
    }

    @BeforeAll
    static void arrancarServidor() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/", ClienteKieTest::atender);
        servidor.start();
    }

    @AfterAll
    static void pararServidor() {
        servidor.stop(0);
    }

    private static void atender(HttpExchange intercambio) throws IOException {
        String cuerpo = new String(intercambio.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String metodo = intercambio.getRequestMethod();
        String ruta = intercambio.getRequestURI().getPath();
        peticiones.add(new Peticion(metodo, ruta, intercambio.getRequestURI().getQuery(), cuerpo,
                intercambio.getRequestHeaders().getFirst("Authorization")));
        Respuesta respuesta = respuestas.getOrDefault(metodo + " " + ruta.substring(BASE.length()),
                new Respuesta(404, "\"Could not find resource\""));
        byte[] bytes = respuesta.cuerpo().getBytes(StandardCharsets.UTF_8);
        intercambio.getResponseHeaders().add("Content-Type", "application/json");
        intercambio.sendResponseHeaders(respuesta.estado(), bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            try (OutputStream salida = intercambio.getResponseBody()) {
                salida.write(bytes);
            }
        }
        intercambio.close();
    }

    /** Respuesta capturada de KIE Server real. */
    private static String capturada(String nombre) {
        try (InputStream entrada = ClienteKieTest.class.getResourceAsStream("/kie/" + nombre + ".json")) {
            return new String(entrada.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static LocalDateTime hora(long milisegundos) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(milisegundos), ZoneId.systemDefault());
    }

    private static KieProperties propiedades(int puerto) {
        return new KieProperties("http://127.0.0.1:" + puerto + BASE, "wbadmin", "wbadmin", CONTAINER, PROCESO, 5000);
    }

    @BeforeEach
    void crearCliente() {
        peticiones.clear();
        respuestas.clear();
        cliente = KieClientConfig.crearCliente(propiedades(servidor.getAddress().getPort()), null, json,
                RestClient.builder());
    }

    @Test
    void modoBd_cadaPeticionVaComoWbadminConAutenticacionBasica() {
        respuestas.put("POST /containers/" + CONTAINER + "/processes/" + PROCESO + "/instances", new Respuesta(201, "143"));

        cliente.iniciarProceso();

        assertThat(peticiones).singleElement().extracting(Peticion::autorizacion)
                .isEqualTo("Basic " + Base64.getEncoder().encodeToString("wbadmin:wbadmin".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void modoOidc_cadaPeticionLlevaElTokenVigente() {
        // El proveedor se consulta en cada petición: un token renovado o de otro usuario se usa al momento
        AtomicInteger contador = new AtomicInteger();
        ClienteKie conToken = KieClientConfig.crearCliente(propiedades(servidor.getAddress().getPort()),
                () -> "token-" + contador.incrementAndGet(), json, RestClient.builder());
        respuestas.put("POST /containers/" + CONTAINER + "/processes/" + PROCESO + "/instances", new Respuesta(201, "143"));

        conToken.iniciarProceso();
        conToken.iniciarProceso();

        assertThat(peticiones).extracting(Peticion::autorizacion).containsExactly("Bearer token-1", "Bearer token-2");
    }

    @Test
    void iniciarProceso_devuelveElIdDeLaInstancia() {
        respuestas.put("POST /containers/" + CONTAINER + "/processes/" + PROCESO + "/instances", new Respuesta(201, "143"));

        assertThat(cliente.iniciarProceso()).isEqualTo(143L);
        assertThat(peticiones).singleElement().satisfies(p -> assertThat(p.cuerpo()).isEqualTo("{}"));
    }

    @Test
    void enviarSenal_llegaALaInstancia() {
        respuestas.put("POST /containers/" + CONTAINER + "/processes/instances/143/signal/SolicitudNuevaCita",
                new Respuesta(200, ""));

        cliente.enviarSenal(143L, ReprogramacionService.SENAL_NUEVA_CITA);

        assertThat(peticiones).singleElement().extracting(Peticion::metodo).isEqualTo("POST");
    }

    @Test
    void completar_enviaLosObjetosDelProcesoEnvueltosConSuClase() throws Exception {
        respuestas.put("PUT /containers/" + CONTAINER + "/tasks/168/states/completed", new Respuesta(201, ""));
        Map<String, Object> salida = new LinkedHashMap<>();
        salida.put("evaluacionMedica", DatosPrueba.evaluacionMedica(true));
        salida.put("cambiaPrescripcion", Boolean.FALSE);

        cliente.completar(168L, "medico", salida);

        Peticion peticion = peticiones.get(0);
        assertThat(peticion.consulta()).isEqualTo("user=medico");
        JsonNode cuerpo = json.readTree(peticion.cuerpo());
        JsonNode evaluacion = cuerpo.path("evaluacionMedica").path("es.prescripcionejercicio.EvaluacionMedica");
        assertThat(evaluacion.path("nombre").asString()).isEqualTo("Lucía");
        // Los enums van como texto dentro del objeto envuelto: KIE Server los guarda tipados
        assertThat(evaluacion.path("nivelActividad").asString()).isEqualTo("MODERADO");
        assertThat(evaluacion.path("necesitaRevisionFisio").asBoolean()).isTrue();
        assertThat(cuerpo.path("cambiaPrescripcion").isBoolean()).isTrue();
        assertThat(cuerpo.path("cambiaPrescripcion").asBoolean()).isFalse();
    }

    @Test
    void completar_reprogramacionCitaViajaConSuClase() throws Exception {
        respuestas.put("PUT /containers/" + CONTAINER + "/tasks/12/states/completed", new Respuesta(201, ""));
        ReprogramacionCita propuesta = new ReprogramacionCita();
        propuesta.setFechaCita("2030-05-14T10:30");
        propuesta.setObservaciones("Acudir con ropa cómoda");

        cliente.completar(12L, "fisio1", Map.of("reprogramacionCita", propuesta));

        assertThat(json.readTree(peticiones.get(0).cuerpo()).path("reprogramacionCita")
                .path("es.prescripcionejercicio.ReprogramacionCita").path("fechaCita").asString())
                .isEqualTo("2030-05-14T10:30");
    }

    @Test
    void reclamarEIniciar_cambianElEstadoComoElUsuario() {
        respuestas.put("PUT /containers/" + CONTAINER + "/tasks/168/states/claimed", new Respuesta(201, ""));
        respuestas.put("PUT /containers/" + CONTAINER + "/tasks/168/states/started", new Respuesta(201, ""));

        cliente.reclamar(168L, "medico");
        cliente.iniciar(168L, "medico");

        assertThat(peticiones).extracting(Peticion::ruta).containsExactly(
                BASE + "/containers/" + CONTAINER + "/tasks/168/states/claimed",
                BASE + "/containers/" + CONTAINER + "/tasks/168/states/started");
        assertThat(peticiones).extracting(Peticion::consulta).containsOnly("user=medico");
    }

    @Test
    void variables_conObjetosYEnumsEnvueltosComoLosDevuelveKieServer() {
        respuestas.put("GET /containers/" + CONTAINER + "/processes/instances/143/variables",
                new Respuesta(200, capturada("variables")));

        Map<String, Object> variables = cliente.variables(143L);

        EvaluacionMedica evaluacion = new VariablesProceso(variables, json).get("evaluacionMedica", EvaluacionMedica.class);
        assertThat(evaluacion.getNombre()).isEqualTo("Lucía");
        assertThat(evaluacion.getNivelActividad()).isEqualTo(NivelActividad.MODERADO);
        assertThat(evaluacion.getObjetivoPrincipal()).isEqualTo(ObjetivoPrincipal.FUERZA);
        assertThat(evaluacion.getFechaCitaFisio()).isEqualTo("2030-05-14T10:30");
        assertThat(variables).containsEntry("plazoTareaVencida", "P5D").containsEntry("initiator", "wbadmin");
    }

    @Test
    void variable_devuelveElValorSuelto() {
        respuestas.put("GET /containers/" + CONTAINER + "/processes/instances/143/variable/plazoTareaVencida",
                new Respuesta(200, "\"P5D\""));

        assertThat(cliente.variable(143L, "plazoTareaVencida")).isEqualTo("P5D");
    }

    @Test
    void tareasPotenciales_conYSinFiltroDeEstado() {
        respuestas.put("GET /queries/tasks/instances/pot-owners", new Respuesta(200, capturada("pot-owners")));

        List<ResumenTarea> tareas = cliente.tareasPotenciales("medico", 0, 50);
        cliente.tareasPotenciales("admin", List.of("Ready", "Reserved"), 1, 10);

        assertThat(tareas).singleElement().isEqualTo(new ResumenTarea(168L, "Evaluación médica", "Ready", 143L,
                hora(1796119468022L), null));
        assertThat(peticiones.get(0).consulta()).isEqualTo("user=medico&page=0&pageSize=50");
        assertThat(peticiones.get(1).consulta()).isEqualTo("user=admin&status=Ready&status=Reserved&page=1&pageSize=10");
    }

    @Test
    void tarea_conSuTaskNameYSusPropietariosPotenciales() {
        respuestas.put("GET /containers/" + CONTAINER + "/tasks/168", new Respuesta(200, capturada("tarea")));

        Tarea tarea = cliente.tarea(168L);

        // KIE Server devuelve "" como propietario de una tarea sin reclamar
        assertThat(tarea).isEqualTo(new Tarea(168L, "Evaluación médica", "EvaluacionMedica", "Ready", 143L, null,
                List.of("admin", "medico")));
        assertThat(peticiones.get(0).consulta()).contains("withAssignments=true");
    }

    @Test
    void tareasDeInstancia_filtraPorEstado() {
        respuestas.put("GET /queries/tasks/instances/process/143", new Respuesta(200, capturada("tareas-instancia")));

        List<ResumenTarea> tareas = cliente.tareasDeInstancia(143L, List.of("Ready", "Reserved", "InProgress"), 0, 20);

        assertThat(tareas).extracting(ResumenTarea::nombre).containsExactly("Evaluación física", "Reprogramar cita");
        assertThat(tareas.get(1).creada()).isEqualTo(hora(1796119470577L));
        assertThat(peticiones.get(0).consulta()).startsWith("status=Ready&status=Reserved&status=InProgress");
    }

    @Test
    void instancia_ySuEstado() {
        respuestas.put("GET /queries/processes/instances/143", new Respuesta(200, capturada("instancia")));
        respuestas.put("GET /queries/processes/instances", new Respuesta(200, capturada("instancias-estado")));

        assertThat(cliente.instancia(143L)).isEqualTo(new InstanciaProceso(143L, InstanciaProceso.ACTIVA));
        assertThat(cliente.instanciasPorEstado(List.of(InstanciaProceso.ACTIVA), 0, 1000))
                .extracting(InstanciaProceso::id).containsExactly(138L, 141L, 143L);
        assertThat(peticiones.get(1).consulta()).isEqualTo("status=1&page=0&pageSize=1000");
    }

    @Test
    void instanciaDesconocida_errorConElCodigo404() {
        assertThatThrownBy(() -> cliente.instancia(999999L))
                .isInstanceOfSatisfying(KieException.class, e -> {
                    assertThat(e.getCodigo()).isEqualTo(404);
                    assertThat(e.noEncontrado()).isTrue();
                });
    }

    @Test
    void completarDosVeces_errorConElCodigoDeKieServer() {
        respuestas.put("PUT /containers/" + CONTAINER + "/tasks/168/states/completed",
                new Respuesta(403, "\"User 'medico' was unable to execute operation 'Complete' on task id 168\""));

        assertThatThrownBy(() -> cliente.completar(168L, "medico", Map.of()))
                .isInstanceOfSatisfying(KieException.class, e -> assertThat(e.getCodigo()).isEqualTo(403))
                .hasMessageContaining("unable to execute operation");
    }

    @Test
    void sinConexion_errorSinCodigo() {
        ClienteKie sinServidor = KieClientConfig.crearCliente(propiedades(1), null, json, RestClient.builder());

        assertThatThrownBy(sinServidor::iniciarProceso)
                .isInstanceOfSatisfying(KieException.class, e -> assertThat(e.getCodigo()).isNull());
    }

    @Test
    void consultaAvanzada_seRegistraYDevuelveLasFilas() throws Exception {
        respuestas.put("PUT /queries/definitions/tiempos", new Respuesta(201, ""));
        respuestas.put("GET /queries/definitions/tiempos/data",
                new Respuesta(200, "[ [ \"Evaluación médica\", 14.0, 7500000.0 ], [ \"Evaluación física\", 3.0, 1200.5 ] ]"));

        cliente.registrarConsulta("tiempos", "${org.kie.server.persistence.ds}", "select 1 as uno");
        List<List<Object>> filas = cliente.consultar("tiempos", 0, 200);

        JsonNode definicion = json.readTree(peticiones.get(0).cuerpo());
        assertThat(definicion.path("query-source").asString()).isEqualTo("${org.kie.server.persistence.ds}");
        assertThat(definicion.path("query-target").asString()).isEqualTo("CUSTOM");
        assertThat(peticiones.get(1).consulta()).isEqualTo("mapper=RawList&page=0&pageSize=200");
        assertThat(filas).hasSize(2);
        assertThat(filas.get(0)).containsExactly("Evaluación médica", 14.0, 7500000.0);
    }

    @Test
    void estadoContenedor_arrancadoONoDesplegado() {
        respuestas.put("GET /containers/" + CONTAINER, new Respuesta(200, capturada("contenedor")));
        assertThat(cliente.estadoContenedor().arrancado()).isTrue();

        respuestas.put("GET /containers/" + CONTAINER, new Respuesta(200,
                "{\"type\":\"FAILURE\",\"msg\":\"Container " + CONTAINER + " is not instantiated.\",\"result\":null}"));
        ClienteKie.EstadoContenedor estado = cliente.estadoContenedor();
        assertThat(estado.arrancado()).isFalse();
        assertThat(estado.estado()).isNull();
        assertThat(estado.mensaje()).contains("is not instantiated");
    }
}

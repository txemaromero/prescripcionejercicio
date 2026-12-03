package es.prescripcionejercicio;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

import org.drools.core.command.runtime.process.SetProcessInstanceVariablesCommand;
import org.drools.core.event.DefaultProcessEventListener;
import org.jbpm.bpmn2.handler.SendTaskHandler;
import org.jbpm.test.JbpmJUnitBaseTestCase;
import org.junit.Before;
import org.junit.Test;
import org.kie.api.event.process.MessageEvent;
import org.kie.api.runtime.KieSession;
import org.kie.api.runtime.manager.RuntimeEngine;
import org.kie.api.runtime.process.ProcessInstance;
import org.kie.api.task.TaskService;
import org.kie.api.task.model.OrganizationalEntity;
import org.kie.api.task.model.Status;
import org.kie.api.task.model.Task;
import org.kie.api.task.model.TaskSummary;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Pruebas del proceso PrescripcionEjercicio con el motor jBPM en memoria (H2).
 * Cubre todos los caminos del proceso principal y los propietarios potenciales de cada tarea.
 */
public class PrescripcionEjercicioProcessTest extends JbpmJUnitBaseTestCase {

    private static final String PROCESS_ID = "exercise-prescription.PrescripcionEjercicio";
    private static final String LOCALE = "en-UK";
    private static final List<Status> PENDIENTES = Arrays.asList(Status.Ready, Status.Reserved, Status.InProgress);
    private static final String SENAL_NUEVA_CITA = "SolicitudNuevaCita";

    private KieSession ksession;
    private TaskService taskService;
    /** Mensajes lanzados por el proceso (los que KIE Server publicaría en Kafka): "nombre:instancia". */
    private final List<String> mensajes = new CopyOnWriteArrayList<>();

    public PrescripcionEjercicioProcessTest() {
        // Fuente de datos H2 + persistencia: las tareas humanas requieren JPA
        super(true, true);
    }

    @Before
    public void prepararMotor() {
        // Los eventos de mensaje se ejecutan con el handler "Send Task" (en KIE Server lo registra el descriptor del
        // kjar) y se notifican a los listeners (la extensión de Kafka los publica desde ahí)
        addWorkItemHandler("Send Task", new SendTaskHandler());
        addProcessEventListener(new DefaultProcessEventListener() {
            @Override
            public void onMessage(MessageEvent evento) {
                mensajes.add(evento.getMessageName() + ":" + evento.getProcessInstance().getId());
            }
        });
        createRuntimeManager("es/prescripcionejercicio/PrescripcionEjercicio.bpmn");
        RuntimeEngine engine = getRuntimeEngine();
        ksession = engine.getKieSession();
        taskService = engine.getTaskService();
    }

    // ---------------------------------------------------------------- caminos del proceso

    @Test
    public void sinRevisionFisio_elProcesoTerminaTrasLaEvaluacionMedica() {
        long pid = iniciar();
        completar(pid, "EvaluacionMedica", "medico", Map.of("evaluacionMedica", evaluacionMedica(false)));

        assertProcessInstanceCompleted(pid);
        assertNodeTriggered(pid, "Evaluación médica", "¿Necesita revisión fisio?", "fin1");
        assertTrue(tareasPendientes(pid).isEmpty());
    }

    @Test
    public void caminoFeliz_hastaSeguimientoFisioterapeutico_propagaLasVariables() {
        long pid = iniciarHastaSeguimientoFisio();

        assertProcessInstanceActive(pid);
        assertEquals("SeguimientoFisio", tareaPendiente(pid).getFormName());

        EvaluacionMedica em = variable(pid, "evaluacionMedica");
        assertEquals("Lucía", em.getNombre());
        assertEquals(ObjetivoPrincipal.FUERZA, em.getObjetivoPrincipal());
        EvaluacionFisica ef = variable(pid, "evaluacionFisica");
        assertEquals(NivelFisico.MEDIO, ef.getEquilibrio());
        PrescripcionFisica pf = variable(pid, "prescripcionFisica");
        assertEquals(Integer.valueOf(8), pf.getDuracionSemanas());
        Entrenamiento en = variable(pid, "entrenamiento");
        assertEquals("Movilidad de cadera\nPuente de glúteo", en.getEjerciciosSeleccionados());
    }

    @Test
    public void seguimientoFisio_sinMedicoNiCambio_creaNuevoSeguimientoFisio() {
        long pid = iniciarHastaSeguimientoFisio();
        completarSeguimientoFisio(pid, 3, false, false);

        assertEquals("SeguimientoFisio", tareaPendiente(pid).getFormName());
        SeguimientoFisio sf = variable(pid, "seguimientoFisio");
        assertEquals(Integer.valueOf(3), sf.getDolorActual());
        assertEquals(Boolean.FALSE, variable(pid, "cambiaPrescripcion"));
    }

    @Test
    public void seguimientoFisio_sinMedicoConCambio_vuelveAPrescripcionFisica() {
        long pid = iniciarHastaSeguimientoFisio();
        completarSeguimientoFisio(pid, 4, false, true);

        Task tarea = tareaPendiente(pid);
        assertEquals("PrescripcionFisica", tarea.getFormName());
        // No se repite la evaluación física: solo existe una instancia de esa tarea
        assertEquals(1, ejecucionesDe(pid, "EvaluacionFisica"));
        assertEquals(Boolean.TRUE, variable(pid, "cambiaPrescripcion"));
    }

    @Test
    public void seguimientoMedico_sinContinuar_finalizaElProceso() {
        long pid = iniciarHastaSeguimientoFisio();
        completarSeguimientoFisio(pid, 5, true, false);
        assertEquals("SeguimientoMedico", tareaPendiente(pid).getFormName());

        completarSeguimientoMedico(pid, false, false);

        assertProcessInstanceCompleted(pid);
        assertNodeTriggered(pid, "Seguimiento médico", "¿Necesita continuar?", "fin2");
    }

    @Test
    public void seguimientoMedico_continuaConCambio_vuelveAPrescripcionFisica() {
        long pid = iniciarHastaSeguimientoFisio();
        completarSeguimientoFisio(pid, 5, true, false);

        completarSeguimientoMedico(pid, true, true);

        assertEquals("PrescripcionFisica", tareaPendiente(pid).getFormName());
        SeguimientoMedico sm = variable(pid, "seguimientoMedico");
        assertEquals(Boolean.TRUE, sm.getNecesitaContinuar());
    }

    @Test
    public void seguimientoMedico_continuaSinCambio_vuelveASeguimientoFisio() {
        long pid = iniciarHastaSeguimientoFisio();
        completarSeguimientoFisio(pid, 5, true, false);

        completarSeguimientoMedico(pid, true, false);

        assertEquals("SeguimientoFisio", tareaPendiente(pid).getFormName());
        assertEquals(2, ejecucionesDe(pid, "SeguimientoFisio"));
    }

    @Test
    public void cicloCompleto_trasCambioDePrescripcionSeRepiteDisenoYPublicacion() {
        long pid = iniciarHastaSeguimientoFisio();
        completarSeguimientoFisio(pid, 4, false, true);

        PrescripcionFisica nueva = prescripcion();
        nueva.setDuracionSemanas(12);
        completar(pid, "PrescripcionFisica", "fisio1", Map.of("prescripcionFisica", nueva));
        completar(pid, "DisenoEntrenamiento", "fisio2", Map.of("entrenamiento", entrenamiento()));
        completar(pid, "SubirEntrenamiento", "fisio2", Map.of());

        assertEquals("SeguimientoFisio", tareaPendiente(pid).getFormName());
        PrescripcionFisica actual = variable(pid, "prescripcionFisica");
        assertEquals(Integer.valueOf(12), actual.getDuracionSemanas());
    }

    // ---------------------------------------------------------------- subproceso de reprogramación (mejora 13.4)

    @Test
    public void solicitudDeNuevaCita_abreLaReprogramacionSinInterrumpirElFlujoPrincipal() {
        long pid = iniciar();
        completar(pid, "EvaluacionMedica", "medico", Map.of("evaluacionMedica", evaluacionMedica(true)));

        ksession.signalEvent(SENAL_NUEVA_CITA, null, pid);

        assertEquals(2, tareasPendientes(pid).size());
        Task reprogramar = tareaPendiente(pid, "ReprogramarCita");
        assertEquals("Reprogramar cita", reprogramar.getName());
        comprobarPropietarios(reprogramar, "fisio1", "admin");

        completarTarea(reprogramar, "fisio1", Map.of("reprogramacionCita", reprogramacion("2026-12-10T10:30")));

        assertProcessInstanceActive(pid);
        assertNodeTriggered(pid, "Solicitud de nueva cita", "Reprogramar cita", "Cita reprogramada");
        ReprogramacionCita guardada = variable(pid, "reprogramacionCita");
        assertEquals("2026-12-10T10:30", guardada.getFechaCita());
        // La evaluación física sigue esperando en el flujo principal
        assertEquals("EvaluacionFisica", tareaPendiente(pid).getFormName());
    }

    @Test
    public void cadaSolicitudAbreUnaReprogramacion_yDespuesElProcesoContinua() {
        long pid = iniciar();
        completar(pid, "EvaluacionMedica", "medico", Map.of("evaluacionMedica", evaluacionMedica(true)));
        ksession.signalEvent(SENAL_NUEVA_CITA, null, pid);
        completarTarea(tareaPendiente(pid, "ReprogramarCita"), "fisio1",
                Map.of("reprogramacionCita", reprogramacion("2026-12-10T10:30")));
        ksession.signalEvent(SENAL_NUEVA_CITA, null, pid);
        completarTarea(tareaPendiente(pid, "ReprogramarCita"), "admin",
                Map.of("reprogramacionCita", reprogramacion("2026-12-14T09:00")));

        assertEquals(2, ejecucionesDe(pid, "ReprogramarCita"));
        ReprogramacionCita ultima = variable(pid, "reprogramacionCita");
        assertEquals("2026-12-14T09:00", ultima.getFechaCita());

        completar(pid, "EvaluacionFisica", "fisio1", Map.of("evaluacionFisica", evaluacionFisica()));
        assertEquals("PrescripcionFisica", tareaPendiente(pid).getFormName());
    }

    @Test
    public void reprogramacion_cerrarElCaso_terminaTodoElProceso() {
        long pid = iniciar();
        completar(pid, "EvaluacionMedica", "medico", Map.of("evaluacionMedica", evaluacionMedica(true)));
        // El paciente canceló o no acudió: fisio1 cierra el caso en lugar de proponer otra fecha
        ksession.signalEvent(SENAL_NUEVA_CITA, null, pid);
        ReprogramacionCita cierre = new ReprogramacionCita();
        cierre.setCerrarCaso(true);
        cierre.setMotivoCierre("El paciente no desea continuar con el tratamiento");
        completarTarea(tareaPendiente(pid, "ReprogramarCita"), "fisio1", Map.of("reprogramacionCita", cierre));

        // El fin «terminate» con alcance de proceso cancela también la evaluación física pendiente
        assertProcessInstanceCompleted(pid);
        assertNodeTriggered(pid, "¿Cerrar el caso?", "Caso cerrado");
        assertTrue(tareasPendientes(pid).isEmpty());
    }

    @Test
    public void reprogramacion_sinCerrarElCaso_soloTerminaElSubproceso() {
        long pid = iniciar();
        completar(pid, "EvaluacionMedica", "medico", Map.of("evaluacionMedica", evaluacionMedica(true)));
        ksession.signalEvent(SENAL_NUEVA_CITA, null, pid);
        ReprogramacionCita propuesta = reprogramacion("2026-12-10T10:30");
        propuesta.setCerrarCaso(false);
        completarTarea(tareaPendiente(pid, "ReprogramarCita"), "fisio1", Map.of("reprogramacionCita", propuesta));

        assertProcessInstanceActive(pid);
        assertNodeTriggered(pid, "¿Cerrar el caso?", "Cita reprogramada");
        assertEquals("EvaluacionFisica", tareaPendiente(pid).getFormName());
    }

    @Test
    public void laSenalNoAfectaAInstanciasTerminadas() {
        long pid = iniciar();
        completar(pid, "EvaluacionMedica", "medico", Map.of("evaluacionMedica", evaluacionMedica(false)));
        assertProcessInstanceCompleted(pid);

        ksession.signalEvent(SENAL_NUEVA_CITA, null);

        assertTrue(tareasPendientes(pid).isEmpty());
    }

    // ---------------------------------------------------------------- propietarios potenciales

    // ---------------------------------------------------------------- temporizadores (mejora 9)

    @Test
    public void sinPlazosAlIniciar_seUsanLosPorDefecto() {
        long pid = iniciar();

        assertEquals("R2/P3D", variable(pid, "plazoRecordatorioCita"));
        assertEquals("P5D", variable(pid, "plazoTareaVencida"));
        assertEquals("EvaluacionMedica", tareaPendiente(pid).getFormName());
        assertTrue(mensajes.isEmpty());
    }

    @Test
    public void recordatorioDeCita_seLanzaCadaPlazoMientrasLaEvaluacionFisicaEstaPendiente() throws Exception {
        long pid = iniciar("R2/PT1S", "PT1H");
        completar(pid, "EvaluacionMedica", "medico", Map.of("evaluacionMedica", evaluacionMedica(true)));

        // Dos recordatorios (R2) sin interrumpir la evaluación física
        esperarMensajes("RecordatorioCita", pid, 2);
        Thread.sleep(1500);
        assertEquals(2, veces("RecordatorioCita", pid));
        assertEquals("EvaluacionFisica", tareaPendiente(pid).getFormName());

        completar(pid, "EvaluacionFisica", "fisio1", Map.of("evaluacionFisica", evaluacionFisica()));
        assertEquals("PrescripcionFisica", tareaPendiente(pid).getFormName());
        assertEquals(0, veces("TareaVencida", pid));
    }

    @Test
    public void completadaATiempo_noHayRecordatorioNiAviso() throws Exception {
        long pid = iniciar("R2/PT2S", "PT2S");
        completar(pid, "EvaluacionMedica", "medico", Map.of("evaluacionMedica", evaluacionMedica(true)));
        completar(pid, "EvaluacionFisica", "fisio1", Map.of("evaluacionFisica", evaluacionFisica()));
        completar(pid, "PrescripcionFisica", "fisio1", Map.of("prescripcionFisica", prescripcion()));
        completar(pid, "DisenoEntrenamiento", "fisio2", Map.of("entrenamiento", entrenamiento()));
        completar(pid, "SubirEntrenamiento", "fisio2", Map.of());

        // Los temporizadores de las tareas completadas se cancelan; los seguimientos no se vigilan
        Thread.sleep(3500);
        assertTrue(mensajes.isEmpty());
        assertEquals("SeguimientoFisio", tareaPendiente(pid).getFormName());
    }

    @Test
    public void tareaVencida_avisaSinInterrumpirLaTarea() throws Exception {
        long pid = iniciar("R1/PT1H", "PT1S");

        esperarMensajes("TareaVencida", pid, 1);
        Task tarea = tareaPendiente(pid);
        assertEquals("EvaluacionMedica", tarea.getFormName());

        completarTarea(tarea, "medico", Map.of("evaluacionMedica", evaluacionMedica(true)));
        // La siguiente tarea vigilada tiene su propio plazo
        esperarMensajes("TareaVencida", pid, 2);
        assertEquals("EvaluacionFisica", tareaPendiente(pid).getFormName());
        assertProcessInstanceActive(pid);
    }

    @Test
    public void reprogramacionVencida_tambienAvisa() throws Exception {
        long pid = iniciar("R1/PT1H", "PT1H");
        completar(pid, "EvaluacionMedica", "medico", Map.of("evaluacionMedica", evaluacionMedica(true)));
        // El plazo se toma al crear cada tarea: se acorta antes de pedir la nueva cita
        ksession.execute(new SetProcessInstanceVariablesCommand(pid, Map.of("plazoTareaVencida", "PT1S")));
        ksession.signalEvent(SENAL_NUEVA_CITA, null, pid);

        esperarMensajes("TareaVencida", pid, 1);
        assertEquals("ReprogramarCita", tareaPendiente(pid, "ReprogramarCita").getFormName());
        assertProcessInstanceActive(pid);
    }

    @Test
    public void propietariosPotenciales_correctosEnCadaTarea() {
        long pid = iniciar();
        comprobarPropietarios(pid, "EvaluacionMedica", "medico", "admin");
        completar(pid, "EvaluacionMedica", "medico", Map.of("evaluacionMedica", evaluacionMedica(true)));

        comprobarPropietarios(pid, "EvaluacionFisica", "fisio1", "admin");
        completar(pid, "EvaluacionFisica", "fisio1", Map.of("evaluacionFisica", evaluacionFisica()));

        comprobarPropietarios(pid, "PrescripcionFisica", "fisio1", "admin");
        completar(pid, "PrescripcionFisica", "fisio1", Map.of("prescripcionFisica", prescripcion()));

        comprobarPropietarios(pid, "DisenoEntrenamiento", "fisio2", "admin");
        completar(pid, "DisenoEntrenamiento", "fisio2", Map.of("entrenamiento", entrenamiento()));

        comprobarPropietarios(pid, "SubirEntrenamiento", "fisio2", "admin");
        completar(pid, "SubirEntrenamiento", "fisio2", Map.of());

        comprobarPropietarios(pid, "SeguimientoFisio", "fisio1", "admin");
        completarSeguimientoFisio(pid, 5, true, false);

        comprobarPropietarios(pid, "SeguimientoMedico", "medico", "admin");
    }

    @Test
    public void admin_veLasTareasDeTodosLosPerfiles() {
        long pid = iniciar();
        assertEquals(1, tareasDe("admin", pid).size());
        assertEquals(1, tareasDe("medico", pid).size());
        assertTrue(tareasDe("fisio1", pid).isEmpty());
        assertTrue(tareasDe("fisio2", pid).isEmpty());

        completar(pid, "EvaluacionMedica", "admin", Map.of("evaluacionMedica", evaluacionMedica(true)));
        assertEquals("EvaluacionFisica", tareaPendiente(pid).getFormName());
        assertEquals(1, tareasDe("admin", pid).size());
        assertTrue(tareasDe("medico", pid).isEmpty());
    }

    @Test
    public void nombreVisibleConTildesYTaskNameTecnico() {
        long pid = iniciar();
        Task tarea = tareaPendiente(pid);
        assertEquals("EvaluacionMedica", tarea.getFormName());
        assertEquals("Evaluación médica", tarea.getName());
    }

    // ---------------------------------------------------------------- utilidades

    private long iniciar() {
        ProcessInstance pi = ksession.startProcess(PROCESS_ID);
        assertNotNull(pi);
        return pi.getId();
    }

    private long iniciar(String plazoRecordatorio, String plazoVencida) {
        ProcessInstance pi = ksession.startProcess(PROCESS_ID,
                Map.of("plazoRecordatorioCita", plazoRecordatorio, "plazoTareaVencida", plazoVencida));
        assertNotNull(pi);
        return pi.getId();
    }

    /** Espera (como mucho 15 s) a que el proceso haya lanzado n veces el mensaje. */
    private void esperarMensajes(String mensaje, long pid, int n) throws InterruptedException {
        long limite = System.currentTimeMillis() + 15_000;
        while (veces(mensaje, pid) < n && System.currentTimeMillis() < limite) {
            Thread.sleep(100);
        }
        assertEquals(mensaje + " lanzado " + n + " veces", n, veces(mensaje, pid));
    }

    private long veces(String mensaje, long pid) {
        return mensajes.stream().filter((mensaje + ":" + pid)::equals).count();
    }

    private long iniciarHastaSeguimientoFisio() {
        long pid = iniciar();
        completar(pid, "EvaluacionMedica", "medico", Map.of("evaluacionMedica", evaluacionMedica(true)));
        completar(pid, "EvaluacionFisica", "fisio1", Map.of("evaluacionFisica", evaluacionFisica()));
        completar(pid, "PrescripcionFisica", "fisio1", Map.of("prescripcionFisica", prescripcion()));
        completar(pid, "DisenoEntrenamiento", "fisio2", Map.of("entrenamiento", entrenamiento()));
        completar(pid, "SubirEntrenamiento", "fisio2", Map.of());
        return pid;
    }

    /** Reclama, inicia y completa la única tarea pendiente, comprobando su TaskName. */
    private void completar(long pid, String taskName, String actor, Map<String, Object> salida) {
        Task tarea = tareaPendiente(pid);
        assertEquals(taskName, tarea.getFormName());
        completarTarea(tarea, actor, salida);
    }

    private void completarTarea(Task tarea, String actor, Map<String, Object> salida) {
        long id = tarea.getId();
        if (tarea.getTaskData().getStatus() == Status.Ready) {
            taskService.claim(id, actor);
        }
        taskService.start(id, actor);
        taskService.complete(id, actor, new HashMap<>(salida));
    }

    /** Tarea pendiente con el TaskName indicado cuando puede haber varias (subproceso de reprogramación). */
    private Task tareaPendiente(long pid, String taskName) {
        List<Task> coincidentes = tareasPendientes(pid).stream()
                .map(t -> taskService.getTaskById(t.getId()))
                .filter(t -> taskName.equals(t.getFormName()))
                .collect(Collectors.toList());
        assertEquals("Debe haber exactamente una tarea " + taskName + " pendiente", 1, coincidentes.size());
        return coincidentes.get(0);
    }

    private void completarSeguimientoFisio(long pid, int dolor, boolean requiereMedico, boolean cambia) {
        SeguimientoFisio sf = new SeguimientoFisio();
        sf.setDolorActual(dolor);
        sf.setAdherencia(80);
        sf.setEvolucion("Evolución favorable");
        sf.setRequiereSeguimientoMedico(requiereMedico);
        sf.setCambiaPrescripcion(cambia);
        Map<String, Object> salida = new HashMap<>();
        salida.put("seguimientoFisio", sf);
        salida.put("cambiaPrescripcion", requiereMedico ? Boolean.FALSE : cambia);
        completar(pid, "SeguimientoFisio", "fisio1", salida);
    }

    private void completarSeguimientoMedico(long pid, boolean continuar, boolean cambia) {
        SeguimientoMedico sm = new SeguimientoMedico();
        sm.setEvolucionClinica("Estable");
        sm.setNecesitaContinuar(continuar);
        sm.setCambiaPrescripcion(cambia);
        Map<String, Object> salida = new HashMap<>();
        salida.put("seguimientoMedico", sm);
        salida.put("cambiaPrescripcion", continuar && cambia);
        completar(pid, "SeguimientoMedico", "medico", salida);
    }

    private List<TaskSummary> tareasPendientes(long pid) {
        return taskService.getTasksByStatusByProcessInstanceId(pid, PENDIENTES, LOCALE);
    }

    private Task tareaPendiente(long pid) {
        List<TaskSummary> pendientes = tareasPendientes(pid);
        assertEquals("Debe haber exactamente una tarea pendiente", 1, pendientes.size());
        return taskService.getTaskById(pendientes.get(0).getId());
    }

    private List<TaskSummary> tareasDe(String actor, long pid) {
        return taskService.getTasksAssignedAsPotentialOwner(actor, LOCALE).stream()
                .filter(t -> t.getProcessInstanceId() == pid)
                .collect(Collectors.toList());
    }

    private long ejecucionesDe(long pid, String taskName) {
        return taskService.getTasksByProcessInstanceId(pid).stream()
                .map(taskService::getTaskById)
                .filter(t -> taskName.equals(t.getFormName()))
                .count();
    }

    private void comprobarPropietarios(long pid, String taskName, String... esperados) {
        Task tarea = tareaPendiente(pid);
        assertEquals(taskName, tarea.getFormName());
        comprobarPropietarios(tarea, esperados);
    }

    private void comprobarPropietarios(Task tarea, String... esperados) {
        Set<String> propietarios = tarea.getPeopleAssignments().getPotentialOwners().stream()
                .map(OrganizationalEntity::getId)
                .collect(Collectors.toSet());
        assertEquals(Set.of(esperados), propietarios);
    }

    @SuppressWarnings("unchecked")
    private <T> T variable(long pid, String nombre) {
        return (T) getVariableValue(nombre, pid, ksession);
    }

    // ---------------------------------------------------------------- datos de prueba (ficticios)

    private static EvaluacionMedica evaluacionMedica(boolean necesitaRevision) {
        EvaluacionMedica em = new EvaluacionMedica();
        em.setNombre("Lucía");
        em.setApellidos("Martínez García");
        em.setEdad(45);
        em.setEmail("paciente@example.com");
        em.setPatologias("Dolor lumbar recurrente");
        em.setPeso(72.5);
        em.setAltura(168.0);
        em.setTensionArterial("120/80");
        em.setFrecuenciaCardiacaReposo(68);
        em.setNivelActividad(NivelActividad.MODERADO);
        em.setRiesgoCardiovascular(RiesgoCardiovascular.BAJO);
        em.setDolorActual(4);
        em.setObjetivoPrincipal(ObjetivoPrincipal.FUERZA);
        em.setNecesitaRevisionFisio(necesitaRevision);
        return em;
    }

    private static EvaluacionFisica evaluacionFisica() {
        EvaluacionFisica ef = new EvaluacionFisica();
        ef.setDolorEscala(4);
        ef.setLimitacionFuncional("Molestia al flexionar el tronco");
        ef.setNivelMovilidad(NivelFisico.MEDIO);
        ef.setEquilibrio(NivelFisico.MEDIO);
        ef.setFuerzaGeneral(NivelFisico.BAJO);
        return ef;
    }

    private static PrescripcionFisica prescripcion() {
        PrescripcionFisica pf = new PrescripcionFisica();
        pf.setDuracionSemanas(8);
        pf.setFrecuenciaSemanal(3);
        pf.setObjetivoPrincipal("Mejorar la movilidad y la fuerza lumbar");
        pf.setTipoTrabajo("Movilidad y fuerza");
        return pf;
    }

    private static ReprogramacionCita reprogramacion(String fecha) {
        ReprogramacionCita rc = new ReprogramacionCita();
        rc.setFechaCita(fecha);
        rc.setObservaciones("Acudir con ropa cómoda");
        return rc;
    }

    private static Entrenamiento entrenamiento() {
        Entrenamiento en = new Entrenamiento();
        en.setNombrePlan("Plan inicial de movilidad y fuerza lumbar");
        en.setIndicacionesGenerales("Realizar los ejercicios sin dolor");
        en.setEjerciciosSeleccionados("Movilidad de cadera\nPuente de glúteo");
        return en;
    }
}

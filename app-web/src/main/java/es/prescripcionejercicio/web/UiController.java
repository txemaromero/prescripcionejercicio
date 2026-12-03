package es.prescripcionejercicio.web;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import tools.jackson.databind.ObjectMapper;
import es.prescripcionejercicio.Entrenamiento;
import es.prescripcionejercicio.EvaluacionFisica;
import es.prescripcionejercicio.EvaluacionMedica;
import es.prescripcionejercicio.NivelActividad;
import es.prescripcionejercicio.NivelFisico;
import es.prescripcionejercicio.ObjetivoPrincipal;
import es.prescripcionejercicio.PrescripcionFisica;
import es.prescripcionejercicio.ReprogramacionCita;
import es.prescripcionejercicio.RiesgoCardiovascular;
import es.prescripcionejercicio.SeguimientoFisio;
import es.prescripcionejercicio.SeguimientoMedico;
import es.prescripcionejercicio.client.ResumenApiClient;
import es.prescripcionejercicio.client.ResumenApiException;
import es.prescripcionejercicio.entity.Ejercicio;
import es.prescripcionejercicio.entity.EmailEnvio;
import es.prescripcionejercicio.kie.ClienteKie;
import es.prescripcionejercicio.kie.KieException;
import es.prescripcionejercicio.kie.ResumenTarea;
import es.prescripcionejercicio.kie.Tarea;
import es.prescripcionejercicio.model.CategoriaTareas;
import es.prescripcionejercicio.model.CrearResumenRequest;
import es.prescripcionejercicio.model.Perfil;
import es.prescripcionejercicio.model.ReglasFormularios;
import es.prescripcionejercicio.model.ResumenResponse;
import es.prescripcionejercicio.model.TaskView;
import es.prescripcionejercicio.model.TextoMultilinea;
import es.prescripcionejercicio.model.TipoTarea;
import es.prescripcionejercicio.model.VariablesProceso;
import es.prescripcionejercicio.repository.EjercicioRepository;
import es.prescripcionejercicio.service.AdherenciaService;
import es.prescripcionejercicio.service.AuditoriaService;
import es.prescripcionejercicio.service.EmailEnvioService;
import es.prescripcionejercicio.service.MetricasProceso;
import es.prescripcionejercicio.service.ReprogramacionService;

/**
 * Núcleo de la gestión de tareas: áreas por perfil, inicio del proceso, listado de tareas de KIE Server
 * y apertura de cada formulario. El actor siempre se obtiene de la sesión autenticada.
 */
@Controller
public class UiController {

    private static final Logger log = LoggerFactory.getLogger(UiController.class);
    private static final String RUTA_PERFIL = "{perfil:medico|fisio1|fisio2|admin}";
    static final String MENSAJE_TAREA_AJENA = "La tarea no está asignada a tu usuario.";
    static final String MENSAJE_CITA_SIN_CONFIRMAR =
            "La evaluación física no está disponible hasta que el paciente confirme la cita.";

    private final ClienteKie clienteKie;
    private final ObjectMapper objectMapper;
    private final EjercicioRepository ejercicioRepository;
    private final EmailEnvioService emailEnvioService;
    private final ResumenApiClient resumenApiClient;
    private final Validator validator;
    private final AuditoriaService auditoriaService;
    private final ReprogramacionService reprogramacionService;
    private final AdherenciaService adherencia;
    private final MetricasProceso metricas;

    public UiController(ClienteKie clienteKie, ObjectMapper objectMapper, EjercicioRepository ejercicioRepository,
                        EmailEnvioService emailEnvioService, ResumenApiClient resumenApiClient, Validator validator,
                        AuditoriaService auditoriaService, ReprogramacionService reprogramacionService,
                        AdherenciaService adherencia, MetricasProceso metricas) {
        this.clienteKie = clienteKie;
        this.objectMapper = objectMapper;
        this.ejercicioRepository = ejercicioRepository;
        this.emailEnvioService = emailEnvioService;
        this.resumenApiClient = resumenApiClient;
        this.validator = validator;
        this.auditoriaService = auditoriaService;
        this.reprogramacionService = reprogramacionService;
        this.adherencia = adherencia;
        this.metricas = metricas;
    }

    // ------------------------------------------------------------------ acceso y áreas

    @GetMapping("/login")
    public String login() {
        return "login";
    }

    /** Tras el login, cada usuario aterriza en el área de su perfil. */
    @GetMapping("/")
    public String home(Authentication authentication) {
        return Perfil.desde(authentication)
                .map(perfil -> "redirect:/" + perfil.getRuta())
                .orElse("redirect:/tasks");
    }

    @GetMapping("/" + RUTA_PERFIL)
    public String area(@PathVariable("perfil") String ruta, Model model) {
        model.addAttribute("area", Perfil.porRuta(ruta).orElseThrow());
        return "area";
    }

    @PostMapping("/start")
    public String startProcess(Authentication authentication, RedirectAttributes redirectAttributes) {
        Long processInstanceId = clienteKie.iniciarProceso();
        log.info("Instancia {} del proceso iniciada por {}", processInstanceId,
                authentication.getName());
        auditoriaService.registrar(authentication.getName(), "PROCESO_INICIADO", "Instancia " + processInstanceId,
                processInstanceId);
        redirectAttributes.addFlashAttribute("mensaje",
                "Se ha iniciado una nueva evaluación médica (instancia " + processInstanceId + ").");
        return "redirect:/tasks";
    }

    // ------------------------------------------------------------------ listado de tareas

    @GetMapping("/tasks")
    public String listTasks(Authentication authentication, Model model) {
        String actor = authentication.getName();
        Perfil perfil = Perfil.desde(authentication)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
        List<ResumenTarea> tareas = clienteKie.tareasPotenciales(actor, 0, 50);

        Map<Long, VariablesProceso> variablesPorInstancia = new HashMap<>();
        Map<TipoTarea, List<TaskView>> porTipo = new EnumMap<>(TipoTarea.class);
        for (ResumenTarea tarea : tareas) {
            TipoTarea tipo = TipoTarea.desde(tarea.nombre()).orElse(null);
            // Filtro adicional por usuario autenticado y nombre de la tarea
            if (tipo == null || !perfil.puedeVer(tipo)) {
                continue;
            }
            // La evaluación física no se muestra hasta que el paciente confirma la cita
            if (tipo == TipoTarea.EVALUACION_FISICA
                    && !pacienteHaConfirmadoRevisionFisicaParaTarea(tarea.processInstanceId())) {
                continue;
            }
            porTipo.computeIfAbsent(tipo, t -> new ArrayList<>())
                    .add(convertirATaskView(tarea, tipo, perfil, variablesPorInstancia));
        }

        List<CategoriaTareas> categorias = perfil.getTareas().stream()
                .map(tipo -> new CategoriaTareas(tipo, porTipo.getOrDefault(tipo, List.of())))
                .toList();
        model.addAttribute("categorias", categorias);
        return "tasks";
    }

    /** ResumenTarea → TaskView con el paciente leído de evaluacionMedica ("Nuevo paciente" en la primera tarea). */
    TaskView convertirATaskView(ResumenTarea tarea, TipoTarea tipo, Perfil perfil,
                                Map<Long, VariablesProceso> variablesPorInstancia) {
        String nombre = "Nuevo paciente";
        String apellidos = "";
        if (tipo != TipoTarea.EVALUACION_MEDICA) {
            VariablesProceso variables = variablesPorInstancia.computeIfAbsent(
                    tarea.processInstanceId(), this::leerVariables);
            EvaluacionMedica evaluacion = variables.get("evaluacionMedica", EvaluacionMedica.class);
            if (evaluacion != null) {
                nombre = evaluacion.getNombre();
                apellidos = evaluacion.getApellidos();
            }
        }
        return new TaskView(tarea.id(), tipo, tarea.estado(), tarea.processInstanceId(), nombre, apellidos,
                "/" + perfil.getRuta() + "/tasks/" + tarea.id());
    }

    // ------------------------------------------------------------------ apertura de tareas

    @GetMapping("/" + RUTA_PERFIL + "/tasks/{id}")
    public String showTask(@PathVariable("perfil") String ruta, @PathVariable Long id,
                           Authentication authentication, Model model, RedirectAttributes redirectAttributes) {
        String actor = authentication.getName();
        Tarea tarea = tareaDelActor(id, authentication);
        TipoTarea tipo = tipoDe(tarea);
        // Acceso directo por URL a la evaluación física sin cita confirmada: bloqueado
        if (tipo == TipoTarea.EVALUACION_FISICA
                && !pacienteHaConfirmadoRevisionFisicaParaTarea(tarea.processInstanceId())) {
            redirectAttributes.addFlashAttribute("error", MENSAJE_CITA_SIN_CONFIRMAR);
            return "redirect:/tasks";
        }

        // Ready → reclamar e iniciar; Reserved → iniciar; InProgress → nada (se puede reabrir)
        switch (String.valueOf(tarea.estado())) {
            case "Ready" -> {
                clienteKie.reclamar(id, actor);
                clienteKie.iniciar(id, actor);
            }
            case "Reserved" -> clienteKie.iniciar(id, actor);
            default -> log.debug("Tarea {} en estado {}: no se reclama ni se inicia", id, tarea.estado());
        }
        auditoriaService.registrar(actor, "TAREA_ABIERTA",
                "Tarea " + id + " (" + tipo.getTaskName() + ") de la instancia " + tarea.processInstanceId(),
                tarea.processInstanceId());
        return mostrarFormulario(ruta, tarea, tipo, leerVariables(tarea.processInstanceId()), model);
    }

    /** Prepara el modelo de la plantilla de cada tarea: datos previos de solo lectura + objeto del formulario. */
    private String mostrarFormulario(String ruta, Tarea tarea, TipoTarea tipo, VariablesProceso variables,
                                     Model model) {
        EvaluacionMedica medica = variables.get("evaluacionMedica", EvaluacionMedica.class);
        model.addAttribute("tarea", new TaskView(tarea.id(), tipo, tarea.estado(), tarea.processInstanceId(),
                medica != null ? medica.getNombre() : "Nuevo paciente", medica != null ? medica.getApellidos() : "",
                "/" + ruta + "/tasks/" + tarea.id()));
        model.addAttribute("accion", "/" + ruta + "/tasks/" + tarea.id() + "/" + tipo.getAccion());
        model.addAttribute("medica", medica);

        switch (tipo) {
            case EVALUACION_MEDICA -> {
                agregarSiFalta(model, "evaluacionMedica", variables.getOrNew("evaluacionMedica", EvaluacionMedica.class));
                model.addAttribute("fechaMinima",
                        LocalDateTime.now().plusMinutes(1).truncatedTo(ChronoUnit.MINUTES).toString());
                model.addAttribute("nivelesActividad", NivelActividad.values());
                model.addAttribute("riesgos", RiesgoCardiovascular.values());
                model.addAttribute("objetivos", ObjetivoPrincipal.values());
            }
            case EVALUACION_FISICA -> {
                agregarSiFalta(model, "evaluacionFisica", new EvaluacionFisica());
                model.addAttribute("nivelesFisicos", NivelFisico.values());
                model.addAttribute("accionAusencia", "/" + ruta + "/tasks/" + tarea.id() + "/no-acudio");
            }
            case PRESCRIPCION_FISICA -> {
                model.addAttribute("fisica", variables.get("evaluacionFisica", EvaluacionFisica.class));
                // Al volver tras un seguimiento se parte de la prescripción vigente
                agregarSiFalta(model, "prescripcionFisica",
                        variables.getOrNew("prescripcionFisica", PrescripcionFisica.class));
            }
            case DISENO_ENTRENAMIENTO -> {
                model.addAttribute("fisica", variables.get("evaluacionFisica", EvaluacionFisica.class));
                model.addAttribute("prescripcion", variables.get("prescripcionFisica", PrescripcionFisica.class));
                Entrenamiento entrenamiento = variables.getOrNew("entrenamiento", Entrenamiento.class);
                agregarSiFalta(model, "entrenamiento", entrenamiento);
                model.addAttribute("ejerciciosMarcados", TextoMultilinea.lineas(entrenamiento.getEjerciciosSeleccionados()));
                model.addAttribute("ejercicios", ejercicioRepository.findByActivoTrue());
            }
            case SUBIR_ENTRENAMIENTO, SEGUIMIENTO_FISIO -> {
                Entrenamiento plan = variables.get("entrenamiento", Entrenamiento.class);
                model.addAttribute("prescripcion", variables.get("prescripcionFisica", PrescripcionFisica.class));
                model.addAttribute("plan", plan);
                model.addAttribute("ejerciciosPlan", TextoMultilinea.lineas(plan != null ? plan.getEjerciciosSeleccionados() : null));
                if (tipo == TipoTarea.SEGUIMIENTO_FISIO) {
                    agregarSiFalta(model, "seguimientoFisio", new SeguimientoFisio());
                    // Mejora 13: sesiones registradas por el paciente desde la publicación del plan vigente
                    PrescripcionFisica prescripcion = variables.get("prescripcionFisica", PrescripcionFisica.class);
                    adherencia.inicioPlan(tarea.processInstanceId()).ifPresent(inicio -> {
                        AdherenciaService.Progreso progreso = adherencia.progreso(tarea.processInstanceId(), inicio,
                                prescripcion != null ? prescripcion.getFrecuenciaSemanal() : null,
                                prescripcion != null ? prescripcion.getDuracionSemanas() : null);
                        model.addAttribute("progreso", progreso);
                        SeguimientoFisio seguimiento = (SeguimientoFisio) model.getAttribute("seguimientoFisio");
                        if (seguimiento != null && seguimiento.getAdherencia() == null && progreso.porcentaje() != null) {
                            seguimiento.setAdherencia(progreso.porcentaje());
                        }
                    });
                }
            }
            case SEGUIMIENTO_MEDICO -> {
                model.addAttribute("seguimientoAnterior", variables.get("seguimientoFisio", SeguimientoFisio.class));
                agregarSiFalta(model, "seguimientoMedico", new SeguimientoMedico());
            }
            case REPROGRAMAR_CITA -> {
                // Propuesta a la que responde el paciente y fecha propuesta anteriormente, si la hubo
                model.addAttribute("solicitud", emailEnvioService.ultimaNotificacion(tarea.processInstanceId())
                        .orElse(null));
                model.addAttribute("fechaMinima",
                        LocalDateTime.now().plusMinutes(1).truncatedTo(ChronoUnit.MINUTES).toString());
                agregarSiFalta(model, "reprogramacionCita", new ReprogramacionCita());
            }
        }
        return tipo.getPlantilla();
    }

    // ------------------------------------------------------------------ envío de formularios (completeTask)

    @PostMapping("/" + RUTA_PERFIL + "/tasks/{id}/evaluacion-medica")
    public String completeMedica(@PathVariable("perfil") String ruta, @PathVariable Long id,
                                 @ModelAttribute("evaluacionMedica") EvaluacionMedica evaluacionMedica,
                                 Authentication authentication, Model model, RedirectAttributes redirectAttributes) {
        Tarea tarea = tareaDelActor(id, authentication);
        String errores = erroresDe(new ReglasFormularios.ContactoPaciente(
                evaluacionMedica.getNombre(), evaluacionMedica.getApellidos(), evaluacionMedica.getEmail()));
        if (!errores.isEmpty()) {
            return volverAlFormulario(ruta, tarea, TipoTarea.EVALUACION_MEDICA, errores, model);
        }
        boolean necesitaRevision = Boolean.TRUE.equals(evaluacionMedica.getNecesitaRevisionFisio());
        evaluacionMedica.setNecesitaRevisionFisio(necesitaRevision);
        // Mejora 11: fecha opcional de la cita con fisioterapia (solo si necesita revisión)
        String fechaIndicada = evaluacionMedica.getFechaCitaFisio();
        LocalDateTime fechaCita = necesitaRevision ? ReglasFormularios.fechaHora(fechaIndicada) : null;
        if (necesitaRevision && fechaIndicada != null && !fechaIndicada.isBlank() && fechaCita == null) {
            return volverAlFormulario(ruta, tarea, TipoTarea.EVALUACION_MEDICA,
                    "La fecha de la cita con fisioterapia no es válida.", model);
        }
        String erroresFecha = erroresDe(new ReglasFormularios.FechaCitaInicial(fechaCita));
        if (!erroresFecha.isEmpty()) {
            return volverAlFormulario(ruta, tarea, TipoTarea.EVALUACION_MEDICA, erroresFecha, model);
        }
        evaluacionMedica.setFechaCitaFisio(fechaCita == null ? null : fechaCita.toString());
        Long processInstanceId = tarea.processInstanceId();
        completar(tarea, authentication, Map.of("evaluacionMedica", evaluacionMedica));

        // Solo tras completar con éxito: notificación asíncrona (Kafka + SMTP) que nunca bloquea el flujo
        if (necesitaRevision) {
            try {
                emailEnvioService.registrarYPublicar(processInstanceId, evaluacionMedica);
                redirectAttributes.addFlashAttribute("mensaje",
                        "Evaluación completada. Se ha enviado al paciente la notificación de la cita con fisioterapia.");
            } catch (RuntimeException e) {
                log.error("No se pudo registrar la notificación de la instancia {}: {}", processInstanceId, e.getMessage());
                redirectAttributes.addFlashAttribute("error",
                        "Evaluación completada, pero no se pudo registrar la notificación al paciente.");
            }
        }
        return "redirect:/tasks";
    }

    @PostMapping("/" + RUTA_PERFIL + "/tasks/{id}/evaluacion-fisica")
    public String completeFisica(@PathVariable Long id,
                                 @ModelAttribute("evaluacionFisica") EvaluacionFisica evaluacionFisica,
                                 Authentication authentication, RedirectAttributes redirectAttributes) {
        // La comprobación de la cita se repite en el envío del formulario
        Tarea tarea = tareaDelActor(id, authentication);
        if (!pacienteHaConfirmadoRevisionFisicaParaTarea(tarea.processInstanceId())) {
            redirectAttributes.addFlashAttribute("error", MENSAJE_CITA_SIN_CONFIRMAR);
            return "redirect:/tasks";
        }
        completar(tarea, authentication, Map.of("evaluacionFisica", evaluacionFisica));
        return "redirect:/tasks";
    }

    @PostMapping("/" + RUTA_PERFIL + "/tasks/{id}/prescripcion")
    public String completePrescripcion(@PathVariable("perfil") String ruta, @PathVariable Long id,
                                       @ModelAttribute("prescripcionFisica") PrescripcionFisica prescripcionFisica,
                                       Authentication authentication, Model model) {
        Tarea tarea = tareaDelActor(id, authentication);
        String errores = erroresDe(new ReglasFormularios.CriteriosPrescripcion(
                prescripcionFisica.getDuracionSemanas(), prescripcionFisica.getFrecuenciaSemanal()));
        if (!errores.isEmpty()) {
            return volverAlFormulario(ruta, tarea, TipoTarea.PRESCRIPCION_FISICA, errores, model);
        }
        completar(tarea, authentication, Map.of("prescripcionFisica", prescripcionFisica));
        return "redirect:/tasks";
    }

    /** Los ejercicios marcados llegan como ids; se guardan sus nombres, uno por línea. */
    @PostMapping("/" + RUTA_PERFIL + "/tasks/{id}/entrenamiento")
    public String completeEntrenamiento(@PathVariable("perfil") String ruta, @PathVariable Long id,
                                        @ModelAttribute("entrenamiento") Entrenamiento entrenamiento,
                                        @RequestParam(name = "ejercicioIds", required = false) List<Long> ejercicioIds,
                                        Authentication authentication, Model model) {
        Tarea tarea = tareaDelActor(id, authentication);
        List<String> nombres = ejercicioIds == null ? List.of() : ejercicioRepository.findAllById(ejercicioIds).stream()
                .filter(Ejercicio::isActivo)
                .map(Ejercicio::getNombre)
                .toList();
        String errores = erroresDe(new ReglasFormularios.DatosPlan(entrenamiento.getNombrePlan()));
        if (nombres.isEmpty()) {
            errores = (errores + " Selecciona al menos un ejercicio del catálogo.").trim();
        }
        if (!errores.isEmpty()) {
            return volverAlFormulario(ruta, tarea, TipoTarea.DISENO_ENTRENAMIENTO, errores, model);
        }
        entrenamiento.setEjerciciosSeleccionados(String.join("\n", nombres));
        completar(tarea, authentication, Map.of("entrenamiento", entrenamiento));
        return "redirect:/tasks";
    }

    @PostMapping("/" + RUTA_PERFIL + "/tasks/{id}/subir-entrenamiento")
    public String completeSubirEntrenamiento(@PathVariable("perfil") String ruta, @PathVariable Long id,
                                             Authentication authentication, RedirectAttributes redirectAttributes) {
        Tarea tarea = tareaDelActor(id, authentication);
        // Reenvío desde una página antigua o doble clic: sin esta comprobación se crearía otro resumen
        if (!"InProgress".equals(tarea.estado())) {
            redirectAttributes.addFlashAttribute("error",
                    "Este entrenamiento ya no está pendiente de publicación (la tarea está " + tarea.estado() + ").");
            return "redirect:/tasks";
        }
        Long processInstanceId = tarea.processInstanceId();
        VariablesProceso variables = leerVariables(processInstanceId);
        EvaluacionMedica medica = variables.get("evaluacionMedica", EvaluacionMedica.class);
        PrescripcionFisica prescripcion = variables.get("prescripcionFisica", PrescripcionFisica.class);
        Entrenamiento entrenamiento = variables.get("entrenamiento", Entrenamiento.class);
        String volverATarea = "redirect:/" + ruta + "/tasks/" + id;
        if (medica == null || prescripcion == null || entrenamiento == null) {
            redirectAttributes.addFlashAttribute("error",
                    "Faltan datos de etapas anteriores en la instancia: no se puede publicar el entrenamiento.");
            return volverATarea;
        }

        CrearResumenRequest peticion = new CrearResumenRequest(processInstanceId, medica.getNombre(),
                medica.getApellidos(), medica.getEmail(), entrenamiento.getNombrePlan(),
                prescripcion.getDuracionSemanas(), prescripcion.getFrecuenciaSemanal(),
                entrenamiento.getIndicacionesGenerales(), entrenamiento.getObservacionesEntrenador(),
                entrenamiento.getEjerciciosSeleccionados());
        ResumenResponse resumen;
        try {
            resumen = resumenApiClient.crearResumen(peticion);
        } catch (ResumenApiException e) {
            // Sin 201 no se completa la tarea: el proceso no avanza sin haber guardado el resumen
            log.warn("Publicación de la instancia {} fallida: {}", processInstanceId, e.getMessage());
            redirectAttributes.addFlashAttribute("error", "No se pudo publicar el entrenamiento porque el servicio "
                    + "de resúmenes no está disponible. La tarea sigue pendiente; inténtalo de nuevo.");
            return volverATarea;
        }
        completar(tarea, authentication, Map.of());

        // Mejora 13.6: el paciente recibe por correo el enlace al resumen (asíncrono, no bloquea el flujo)
        try {
            emailEnvioService.notificarResumen(processInstanceId, medica, resumen.getTokenAcceso());
            redirectAttributes.addFlashAttribute("mensaje",
                    "Entrenamiento publicado. Se ha enviado al paciente el enlace a este resumen.");
        } catch (RuntimeException e) {
            log.error("No se pudo registrar el correo del resumen de la instancia {}: {}", processInstanceId, e.getMessage());
            redirectAttributes.addFlashAttribute("error",
                    "Entrenamiento publicado, pero no se pudo registrar el correo con el enlace al paciente.");
        }
        return "redirect:/entrenamiento/resumen/" + resumen.getTokenAcceso();
    }

    /** Si se requiere seguimiento médico, cambiaPrescripcion=false: lo decide el médico. */
    @PostMapping("/" + RUTA_PERFIL + "/tasks/{id}/seguimiento-fisio")
    public String completeSeguimientoFisio(@PathVariable Long id,
                                           @ModelAttribute("seguimientoFisio") SeguimientoFisio seguimientoFisio,
                                           Authentication authentication) {
        Tarea tarea = tareaDelActor(id, authentication);
        boolean requiereMedico = Boolean.TRUE.equals(seguimientoFisio.getRequiereSeguimientoMedico());
        boolean cambiaPrescripcion = !requiereMedico && Boolean.TRUE.equals(seguimientoFisio.getCambiaPrescripcion());
        seguimientoFisio.setRequiereSeguimientoMedico(requiereMedico);
        seguimientoFisio.setCambiaPrescripcion(cambiaPrescripcion);
        // Valor explícito siempre, para no arrastrar el de una iteración anterior
        completar(tarea, authentication, Map.of(
                "seguimientoFisio", seguimientoFisio,
                "cambiaPrescripcion", cambiaPrescripcion));
        return "redirect:/tasks";
    }

    /** Si el paciente no continúa, cambiaPrescripcion=false y el proceso finaliza. */
    @PostMapping("/" + RUTA_PERFIL + "/tasks/{id}/seguimiento-medico")
    public String completeSeguimientoMedico(@PathVariable Long id,
                                            @ModelAttribute("seguimientoMedico") SeguimientoMedico seguimientoMedico,
                                            Authentication authentication) {
        Tarea tarea = tareaDelActor(id, authentication);
        boolean continuar = Boolean.TRUE.equals(seguimientoMedico.getNecesitaContinuar());
        boolean cambiaPrescripcion = continuar && Boolean.TRUE.equals(seguimientoMedico.getCambiaPrescripcion());
        seguimientoMedico.setNecesitaContinuar(continuar);
        seguimientoMedico.setCambiaPrescripcion(cambiaPrescripcion);
        completar(tarea, authentication, Map.of(
                "seguimientoMedico", seguimientoMedico,
                "cambiaPrescripcion", cambiaPrescripcion));
        return "redirect:/tasks";
    }

    /**
     * Subproceso de reprogramación: guarda la propuesta en el proceso y, tras completar la tarea, revoca los
     * enlaces anteriores y notifica al paciente la nueva fecha (Kafka + SMTP, sin bloquear el flujo).
     */
    @PostMapping("/" + RUTA_PERFIL + "/tasks/{id}/reprogramar-cita")
    public String completeReprogramarCita(@PathVariable("perfil") String ruta, @PathVariable Long id,
                                          @ModelAttribute("reprogramacionCita") ReprogramacionCita reprogramacionCita,
                                          Authentication authentication, Model model,
                                          RedirectAttributes redirectAttributes) {
        Tarea tarea = tareaDelActor(id, authentication);
        if (Boolean.TRUE.equals(reprogramacionCita.getCerrarCaso())) {
            return cerrarCaso(ruta, tarea, reprogramacionCita, authentication, model, redirectAttributes);
        }
        reprogramacionCita.setCerrarCaso(false);
        reprogramacionCita.setMotivoCierre(null);
        LocalDateTime fechaCita = ReglasFormularios.fechaHora(reprogramacionCita.getFechaCita());
        String observaciones = reprogramacionCita.getObservaciones() == null
                || reprogramacionCita.getObservaciones().isBlank() ? null : reprogramacionCita.getObservaciones().strip();
        String errores = erroresDe(new ReglasFormularios.DatosReprogramacion(fechaCita, observaciones));
        if (!errores.isEmpty()) {
            return volverAlFormulario(ruta, tarea, TipoTarea.REPROGRAMAR_CITA, errores, model);
        }
        Long processInstanceId = tarea.processInstanceId();
        EvaluacionMedica paciente = leerVariables(processInstanceId).get("evaluacionMedica", EvaluacionMedica.class);
        if (paciente == null) {
            return volverAlFormulario(ruta, tarea, TipoTarea.REPROGRAMAR_CITA,
                    "La instancia no tiene datos del paciente: no se puede enviar la nueva propuesta.", model);
        }
        reprogramacionCita.setFechaCita(fechaCita.toString());
        reprogramacionCita.setObservaciones(observaciones);
        completar(tarea, authentication, Map.of("reprogramacionCita", reprogramacionCita));

        String cuando = fechaCita.format(DateTimeFormatter.ofPattern("dd/MM/yyyy 'a las' HH:mm"));
        try {
            emailEnvioService.reprogramar(processInstanceId, paciente, fechaCita, observaciones);
            auditoriaService.registrar(authentication.getName(), "CITA_REPROGRAMADA",
                    "Instancia " + processInstanceId + ": " + fechaCita, processInstanceId);
            redirectAttributes.addFlashAttribute("mensaje",
                    "Cita reprogramada. Se ha enviado al paciente la nueva propuesta (" + cuando + ").");
        } catch (RuntimeException e) {
            log.error("No se pudo registrar la nueva propuesta de la instancia {}: {}", processInstanceId, e.getMessage());
            redirectAttributes.addFlashAttribute("error",
                    "Cita reprogramada (" + cuando + "), pero no se pudo registrar la notificación al paciente.");
        }
        return "redirect:/tasks";
    }

    /**
     * Mejora 10: en lugar de proponer otra fecha, fisio1 cierra el caso (el paciente canceló o no acudió y no
     * continuará). El proceso termina (fin «terminate» del subproceso) y los enlaces del paciente dejan de valer.
     */
    private String cerrarCaso(String ruta, Tarea tarea, ReprogramacionCita formulario,
                              Authentication authentication, Model model, RedirectAttributes redirectAttributes) {
        String motivo = formulario.getMotivoCierre() == null ? null : formulario.getMotivoCierre().strip();
        String errores = erroresDe(new ReglasFormularios.DatosCierreCaso(motivo));
        if (!errores.isEmpty()) {
            return volverAlFormulario(ruta, tarea, TipoTarea.REPROGRAMAR_CITA, errores, model);
        }
        ReprogramacionCita cierre = new ReprogramacionCita();
        cierre.setCerrarCaso(true);
        cierre.setMotivoCierre(motivo);
        Long processInstanceId = tarea.processInstanceId();
        completar(tarea, authentication, Map.of("reprogramacionCita", cierre));
        emailEnvioService.revocarCitas(processInstanceId);
        auditoriaService.registrar(authentication.getName(), "CASO_CERRADO",
                "Instancia " + processInstanceId + ": " + motivo, processInstanceId);
        redirectAttributes.addFlashAttribute("mensaje",
                "Caso cerrado: el proceso ha terminado y los enlaces del paciente ya no son válidos.");
        return "redirect:/tasks";
    }

    /**
     * Mejora 10: el paciente confirmó la cita pero no acudió. La evaluación física vuelve a esperar una cita
     * confirmada y fisio1 recibe la tarea «Reprogramar cita» (señal SolicitudNuevaCita) para proponer otra fecha o
     * cerrar el caso.
     */
    @PostMapping("/" + RUTA_PERFIL + "/tasks/{id}/no-acudio")
    public String registrarAusencia(@PathVariable("perfil") String ruta, @PathVariable Long id,
                                    Authentication authentication, RedirectAttributes redirectAttributes) {
        Tarea tarea = tareaDelActor(id, authentication);
        if (tipoDe(tarea) != TipoTarea.EVALUACION_FISICA) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Solo se registra la ausencia a la evaluación física");
        }
        Long processInstanceId = tarea.processInstanceId();
        Optional<EmailEnvio> envio = emailEnvioService.registrarAusencia(processInstanceId);
        if (envio.isEmpty()) {
            redirectAttributes.addFlashAttribute("error", "Solo se puede registrar la ausencia a una cita confirmada.");
            return "redirect:/tasks";
        }
        auditoriaService.registrar(authentication.getName(), "AUSENCIA_REGISTRADA",
                "Instancia " + processInstanceId + " (notificación " + envio.get().getId() + ")", processInstanceId);
        boolean entregada = reprogramacionService.solicitar(envio.get());
        redirectAttributes.addFlashAttribute("mensaje", "Ausencia registrada. La evaluación física queda en espera de "
                + "una nueva cita: la tarea «Reprogramar cita» "
                + (entregada ? "ya está en el listado." : "aparecerá en cuanto KIE Server responda."));
        return "redirect:/tasks";
    }

    /** Envía a KIE Server las variables de salida de la tarea en nombre del usuario autenticado. */
    private void completar(Tarea tarea, Authentication authentication, Map<String, Object> variables) {
        clienteKie.completar(tarea.id(), authentication.getName(), variables);
        log.info("Tarea {} completada por {} con las variables {}", tarea.id(), authentication.getName(),
                variables.keySet());
        metricas.tareaCompletada(tarea.taskName());
        auditoriaService.registrar(authentication.getName(), "TAREA_COMPLETADA", "Tarea " + tarea.id(),
                tarea.processInstanceId());
    }

    // ------------------------------------------------------------------ utilidades

    /**
     * Tarea con sus asignaciones, solo si el usuario puede atenderla: es su propietario actual o, si nadie la
     * ha reclamado, uno de sus propietarios potenciales. Si no, 403 (aunque el prefijo de la ruta sea el suyo).
     */
    private Tarea tareaDelActor(Long id, Authentication authentication) {
        Tarea tarea = clienteKie.tarea(id);
        String actor = authentication.getName();
        String propietario = tarea.propietario();
        boolean permitida = propietario != null && !propietario.isBlank()
                ? propietario.equals(actor)
                : tarea.propietariosPotenciales() != null && tarea.propietariosPotenciales().contains(actor);
        if (!permitida) {
            log.warn("{} intentó acceder a la tarea {} (propietario: {}, potenciales: {})", actor, id, propietario,
                    tarea.propietariosPotenciales());
            auditoriaService.registrar(actor, "TAREA_AJENA", "Tarea " + id, tarea.processInstanceId());
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, MENSAJE_TAREA_AJENA);
        }
        return tarea;
    }

    /** true solo si la última notificación de la instancia tiene la respuesta CONFIRMADO. */
    boolean pacienteHaConfirmadoRevisionFisicaParaTarea(Long processInstanceId) {
        return emailEnvioService.pacienteHaConfirmado(processInstanceId);
    }

    private TipoTarea tipoDe(Tarea tarea) {
        return TipoTarea.desde(tarea.taskName(), tarea.nombre())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Tipo de tarea desconocido: " + tarea.nombre()));
    }

    private VariablesProceso leerVariables(Long processInstanceId) {
        return new VariablesProceso(
                clienteKie.variables(processInstanceId), objectMapper);
    }

    private static void agregarSiFalta(Model model, String nombre, Object valor) {
        if (!model.containsAttribute(nombre)) {
            model.addAttribute(nombre, valor);
        }
    }

    /** Mensajes de las reglas incumplidas (vacío si los datos son válidos). */
    private String erroresDe(Object datos) {
        return validator.validate(datos).stream()
                .map(ConstraintViolation::getMessage)
                .distinct()
                .sorted()
                .collect(Collectors.joining(" "));
    }

    /** Vuelve a mostrar el formulario con lo enviado por el usuario y el motivo por el que no se completa. */
    private String volverAlFormulario(String ruta, Tarea tarea, TipoTarea tipo, String error, Model model) {
        model.addAttribute("error", error);
        return mostrarFormulario(ruta, tarea, tipo, leerVariables(tarea.processInstanceId()), model);
    }

    /**
     * Errores de KIE Server: 404 si la tarea o la instancia no existen, 409 si rechaza la operación en el
     * estado actual (tarea ya completada, en manos de otro profesional...) y 503 si no se puede contactar.
     */
    @ExceptionHandler(KieException.class)
    public String errorKie(KieException excepcion, Model model, HttpServletResponse response) {
        Integer codigo = excepcion.getCodigo();
        if (codigo != null && codigo == HttpStatus.NOT_FOUND.value()) {
            log.warn("KIE Server no encuentra el recurso: {}", excepcion.getMessage());
            response.setStatus(HttpStatus.NOT_FOUND.value());
            model.addAttribute("titulo", "Tarea no encontrada");
            model.addAttribute("mensaje", "La tarea o la instancia del proceso no existe en el motor de procesos.");
        } else if (codigo != null && codigo >= 400 && codigo < 500 && codigo != HttpStatus.UNAUTHORIZED.value()) {
            log.warn("KIE Server rechaza la operación ({}): {}", codigo, excepcion.getMessage());
            response.setStatus(HttpStatus.CONFLICT.value());
            model.addAttribute("titulo", "Operación no permitida");
            model.addAttribute("mensaje", "El motor de procesos ha rechazado la operación: puede que la tarea ya esté "
                    + "completada o la esté atendiendo otro profesional. Vuelve al listado de tareas.");
        } else {
            log.error("Error al comunicarse con KIE Server: {}", excepcion.getMessage());
            response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
            model.addAttribute("titulo", "No se pudo completar la operación");
            model.addAttribute("mensaje", "El motor de procesos no ha podido atender la petición. Comprueba que "
                    + "KIE Server está en marcha y que el contenedor del proceso está desplegado, y vuelve a intentarlo.");
        }
        model.addAttribute("detalle", excepcion.getMessage());
        return "error_kie";
    }
}

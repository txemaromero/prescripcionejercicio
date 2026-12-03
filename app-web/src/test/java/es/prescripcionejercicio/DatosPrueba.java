package es.prescripcionejercicio;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import es.prescripcionejercicio.kie.ResumenTarea;
import es.prescripcionejercicio.kie.Tarea;

/** Objetos ficticios de KIE Server y del proceso para las pruebas. */
public final class DatosPrueba {

    /** Respuesta de resumen-api (formato JSON de la API). */
    public static final String JSON_RESUMEN = """
            {"id":17,"processInstanceId":9999,"nombrePaciente":"Lucía","apellidosPaciente":"Martínez García",
             "emailPaciente":"paciente@example.com","nombrePlan":"Plan inicial de movilidad y fuerza lumbar",
             "duracionSemanas":8,"frecuenciaSemanal":3,"indicacionesGenerales":"Calentar 5 minutos",
             "observacionesEntrenador":"Progresar según tolerancia",
             "ejerciciosSeleccionados":"Movilidad de cadera\\nPuente de glúteo",
             "tokenAcceso":"8bf660bd-1d7f-4f6e-9a39-2f6d3c1b0a11","fechaCreacion":"2026-08-29T18:41:39.729448"}
            """;

    private DatosPrueba() {
    }

    public static ResumenTarea resumen(long id, String nombreVisible, String estado, long processInstanceId) {
        return new ResumenTarea(id, nombreVisible, estado, processInstanceId, LocalDateTime.now(), null);
    }

    /** Tarea sin propietario actual; los propietarios potenciales son los del BPMN para ese TaskName. */
    public static Tarea instancia(long id, String taskName, String nombreVisible, String estado,
                                  long processInstanceId) {
        return instancia(id, taskName, nombreVisible, estado, processInstanceId, null);
    }

    public static Tarea instancia(long id, String taskName, String nombreVisible, String estado,
                                  long processInstanceId, String propietarioActual) {
        return new Tarea(id, nombreVisible, taskName, estado, processInstanceId, propietarioActual,
                propietariosPotenciales(taskName));
    }

    private static List<String> propietariosPotenciales(String taskName) {
        return switch (taskName) {
            case "EvaluacionMedica", "SeguimientoMedico" -> List.of("medico", "admin");
            case "EvaluacionFisica", "PrescripcionFisica", "SeguimientoFisio", "ReprogramarCita" ->
                    List.of("fisio1", "admin");
            case "DisenoEntrenamiento", "SubirEntrenamiento" -> List.of("fisio2", "admin");
            default -> List.of();
        };
    }

    public static EvaluacionMedica evaluacionMedica(boolean necesitaRevision) {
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

    public static EvaluacionFisica evaluacionFisica() {
        EvaluacionFisica ef = new EvaluacionFisica();
        ef.setDolorEscala(4);
        ef.setLimitacionFuncional("Molestia al flexionar el tronco");
        ef.setNivelMovilidad(NivelFisico.MEDIO);
        ef.setEquilibrio(NivelFisico.MEDIO);
        ef.setFuerzaGeneral(NivelFisico.BAJO);
        ef.setRecomendacionesFisio("Movilidad y fortalecimiento progresivo");
        return ef;
    }

    public static PrescripcionFisica prescripcion() {
        PrescripcionFisica pf = new PrescripcionFisica();
        pf.setDuracionSemanas(8);
        pf.setFrecuenciaSemanal(3);
        pf.setObjetivoPrincipal("Mejorar la movilidad lumbar");
        pf.setTipoTrabajo("Movilidad y fuerza");
        pf.setRestricciones("Sin impactos");
        return pf;
    }

    public static Entrenamiento entrenamiento() {
        Entrenamiento en = new Entrenamiento();
        en.setNombrePlan("Plan inicial de movilidad y fuerza lumbar");
        en.setIndicacionesGenerales("Calentar 5 minutos");
        en.setObservacionesEntrenador("Progresar según tolerancia");
        en.setEjerciciosSeleccionados("Movilidad de cadera\nPuente de glúteo");
        return en;
    }

    /** Variables de proceso como las devuelve KIE Server tras el diseño del entrenamiento. */
    public static Map<String, Object> variablesHastaEntrenamiento() {
        Map<String, Object> variables = new HashMap<>();
        variables.put("evaluacionMedica", evaluacionMedica(true));
        variables.put("evaluacionFisica", evaluacionFisica());
        variables.put("prescripcionFisica", prescripcion());
        variables.put("entrenamiento", entrenamiento());
        return variables;
    }
}

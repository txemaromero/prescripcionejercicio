package es.prescripcionejercicio.prueba;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.kie.kogito.Model;
import org.kie.kogito.auth.IdentityProviders;
import org.kie.kogito.auth.SecurityPolicy;
import org.kie.kogito.process.Process;
import org.kie.kogito.process.ProcessInstance;
import org.kie.kogito.process.SignalFactory;
import org.kie.kogito.process.WorkItem;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;

import es.prescripcionejercicio.EvaluacionMedica;
import es.prescripcionejercicio.ReprogramacionCita;

/**
 * Mejora 20: el BPMN del proyecto (adaptado por adaptar_bpmn.py) en el motor de Apache KIE 10.2. Cada prueba deja
 * constancia de un comportamiento que el estudio compara con jBPM 7.73 (../README.md).
 */
@SpringBootTest(classes = AplicacionPrueba.class)
@EmbeddedKafka(partitions = 1, topics = {"proceso.recordatorio-cita", "proceso.tarea-vencida"})
class ProcesoEnApacheKieTest {

    private static final int ACTIVA = org.kie.api.runtime.process.ProcessInstance.STATE_ACTIVE;
    private static final int COMPLETADA = org.kie.api.runtime.process.ProcessInstance.STATE_COMPLETED;
    private static final int ABORTADA = org.kie.api.runtime.process.ProcessInstance.STATE_ABORTED;
    private static final String UUID = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    @Autowired
    @Qualifier("exercise-prescription.PrescripcionEjercicio")
    Process<? extends Model> proceso;

    @Autowired
    EmbeddedKafkaBroker broker;

    private ProcessInstance<?> iniciar(Map<String, Object> variables) {
        Model modelo = proceso.createModel();
        modelo.fromMap(variables);
        ProcessInstance<?> instancia = proceso.createInstance(modelo);
        instancia.start();
        return instancia;
    }

    private static SecurityPolicy como(String usuario) {
        return SecurityPolicy.of(IdentityProviders.of(usuario, List.of()));
    }

    /** TaskName de las tareas que el usuario puede atender (propietarios potenciales del BPMN). */
    private static List<String> tareas(ProcessInstance<?> instancia, String usuario) {
        return instancia.workItems(como(usuario)).stream()
                .map(t -> String.valueOf(t.getParameters().get("TaskName"))).sorted().toList();
    }

    private static void completar(ProcessInstance<?> instancia, String usuario, String taskName,
                                  Map<String, Object> salida) {
        WorkItem tarea = instancia.workItems(como(usuario)).stream()
                .filter(t -> taskName.equals(t.getParameters().get("TaskName"))).findFirst().orElseThrow();
        instancia.completeWorkItem(tarea.getId(), salida, como(usuario));
    }

    private static EvaluacionMedica evaluacion(boolean revisionFisio) {
        EvaluacionMedica evaluacion = new EvaluacionMedica();
        evaluacion.setNombre("Lucía");
        evaluacion.setNecesitaRevisionFisio(revisionFisio);
        return evaluacion;
    }

    @Test
    void sinRevisionFisioElCasoTerminaTrasLaEvaluacionMedica() {
        ProcessInstance<?> instancia = iniciar(Map.of());

        // El identificador de la instancia es un UUID (en jBPM 7, un número)
        assertThat(instancia.id()).matches(UUID);
        // La tarea de script en Java (kcontext, System.getProperty) fija los plazos por defecto
        assertThat(((Model) instancia.variables()).toMap())
                .containsEntry("plazoRecordatorioCita", "R2/P3D").containsEntry("plazoTareaVencida", "P5D");
        // Propietarios potenciales del BPMN, igual que en jBPM 7
        assertThat(tareas(instancia, "medico")).containsExactly("EvaluacionMedica");
        assertThat(tareas(instancia, "fisio1")).isEmpty();

        completar(instancia, "medico", "EvaluacionMedica", Map.of("evaluacionMedica", evaluacion(false)));

        assertThat(instancia.status()).isEqualTo(COMPLETADA);
    }

    @Test
    void laSenalAbreLaReprogramacionYCerrarElCasoLoInterrumpe() {
        ProcessInstance<?> instancia = iniciar(Map.of());
        completar(instancia, "medico", "EvaluacionMedica", Map.of("evaluacionMedica", evaluacion(true)));
        assertThat(tareas(instancia, "fisio1")).containsExactly("EvaluacionFisica");

        // Subproceso de evento no interrumpible: la evaluación física sigue pendiente
        instancia.send(SignalFactory.of("SolicitudNuevaCita", null));
        assertThat(tareas(instancia, "fisio1")).containsExactly("EvaluacionFisica", "ReprogramarCita");

        ReprogramacionCita cierre = new ReprogramacionCita();
        cierre.setCerrarCaso(true);
        cierre.setMotivoCierre("El paciente no continúa");
        completar(instancia, "fisio1", "ReprogramarCita", Map.of("reprogramacionCita", cierre));

        // Con la adaptación 3 el caso se cierra y se cancela la evaluación física pendiente, pero la instancia queda
        // abortada (3), no completada (2) como con el fin «terminate» de jBPM 7
        assertThat(instancia.status()).isEqualTo(ABORTADA);
        assertThat(tareas(instancia, "fisio1")).isEmpty();
    }

    @Test
    void elTemporizadorDeTareaVencidaPublicaUnCloudEventEnKafka() throws Exception {
        Map<String, Object> propiedades = KafkaTestUtils.consumerProps("prueba-apache-kie", "false", broker);
        propiedades.put("auto.offset.reset", "earliest");
        try (Consumer<String, String> consumidor = new DefaultKafkaConsumerFactory<>(propiedades,
                new StringDeserializer(), new StringDeserializer()).createConsumer()) {
            broker.consumeFromAnEmbeddedTopic(consumidor, "proceso.tarea-vencida");

            // Plazos de la instancia: temporizador de borde con la expresión #{plazoTareaVencida}
            ProcessInstance<?> instancia = iniciar(Map.of("plazoTareaVencida", "PT2S", "plazoRecordatorioCita", "R1/PT1H"));

            ConsumerRecord<String, String> mensaje = KafkaTestUtils.getSingleRecord(consumidor, "proceso.tarea-vencida",
                    Duration.ofSeconds(30));
            // CloudEvent con la instancia en la extensión kogitoprocinstanceid (no en source, como en KIE Server 7)
            assertThat(mensaje.value())
                    .contains("\"specversion\":\"1.0\"", "\"type\":\"TareaVencida\"",
                            "\"source\":\"/process/exercise-prescription.PrescripcionEjercicio\"",
                            "\"kogitoprocinstanceid\":\"" + instancia.id() + "\"", "\"data\":\"PT2S\"");
            // No interrumpible: la tarea sigue pendiente
            assertThat(instancia.status()).isEqualTo(ACTIVA);
            assertThat(tareas(instancia, "medico")).containsExactly("EvaluacionMedica");
        }
    }
}

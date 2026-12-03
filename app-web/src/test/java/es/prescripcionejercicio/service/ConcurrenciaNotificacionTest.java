package es.prescripcionejercicio.service;

import java.time.LocalDateTime;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import es.prescripcionejercicio.DatosPrueba;
import es.prescripcionejercicio.PruebaWebBase;
import es.prescripcionejercicio.entity.EmailEnvio;
import es.prescripcionejercicio.entity.EstadoEnvio;
import es.prescripcionejercicio.entity.EstadoRespuesta;
import es.prescripcionejercicio.repository.EmailEnvioRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * El consumidor de Kafka marca la notificación como enviada justo después de entregar el correo, y el paciente
 * puede responder desde ese mismo correo antes de que termine: las dos transacciones actualizan la misma fila y
 * ninguna debe pisar lo que guardó la otra.
 */
class ConcurrenciaNotificacionTest extends PruebaWebBase {

    @Autowired
    private EmailEnvioService emailEnvioService;

    @Autowired
    private EmailEnvioRepository emailEnvioRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private EmailEnvio registrar(long processInstanceId) {
        when(emailKafkaProducer.publicar(any())).thenReturn(CompletableFuture.completedFuture(null));
        return emailEnvioService.registrarYPublicar(processInstanceId, DatosPrueba.evaluacionMedica(true));
    }

    @Test
    void respuestaMientrasSeMarcaComoEnviada_seConservanLasDos() {
        EmailEnvio envio = registrar(901L);

        new TransactionTemplate(transactionManager).executeWithoutResult(estado -> {
            // El consumidor carga la notificación todavía sin respuesta...
            EmailEnvio cargada = emailEnvioRepository.findById(envio.getId()).orElseThrow();
            // ...el paciente responde en otra transacción, que se confirma antes...
            CompletableFuture.runAsync(() -> emailEnvioService.registrarRespuesta(envio.getTokenRespuesta(),
                    EstadoRespuesta.SOLICITA_NUEVA_CITA)).join();
            // ...y después el consumidor la marca como enviada
            cargada.setEstadoEnvio(EstadoEnvio.ENVIADO);
            cargada.setFechaEnvio(LocalDateTime.now());
        });

        EmailEnvio guardada = emailEnvioRepository.findById(envio.getId()).orElseThrow();
        assertThat(guardada.getEstadoEnvio()).isEqualTo(EstadoEnvio.ENVIADO);
        assertThat(guardada.getEstadoRespuesta()).isEqualTo(EstadoRespuesta.SOLICITA_NUEVA_CITA);
        assertThat(guardada.getFechaRespuesta()).isNotNull();
    }

    @Test
    void marcadaComoEnviadaMientrasResponde_seConservanLasDos() {
        EmailEnvio envio = registrar(902L);

        new TransactionTemplate(transactionManager).executeWithoutResult(estado -> {
            // La respuesta del paciente carga la notificación todavía pendiente de envío...
            EmailEnvio cargada = emailEnvioRepository.findById(envio.getId()).orElseThrow();
            // ...el consumidor la marca como enviada en otra transacción...
            CompletableFuture.runAsync(() -> emailEnvioService.marcarEnviado(envio.getId())).join();
            // ...y después se guarda la respuesta
            cargada.setEstadoRespuesta(EstadoRespuesta.SOLICITA_NUEVA_CITA);
            cargada.setFechaRespuesta(LocalDateTime.now());
        });

        EmailEnvio guardada = emailEnvioRepository.findById(envio.getId()).orElseThrow();
        assertThat(guardada.getEstadoEnvio()).isEqualTo(EstadoEnvio.ENVIADO);
        assertThat(guardada.getFechaEnvio()).isNotNull();
        assertThat(guardada.getEstadoRespuesta()).isEqualTo(EstadoRespuesta.SOLICITA_NUEVA_CITA);
    }
}

package es.prescripcionejercicio.service;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.EvaluacionMedica;
import es.prescripcionejercicio.entity.EmailEnvio;
import es.prescripcionejercicio.entity.EstadoEnvio;
import es.prescripcionejercicio.entity.EstadoRespuesta;
import es.prescripcionejercicio.entity.TipoNotificacion;
import es.prescripcionejercicio.model.EventoEmail;
import es.prescripcionejercicio.model.ReglasFormularios;
import es.prescripcionejercicio.model.RespuestaCita;
import es.prescripcionejercicio.repository.EmailEnvioRepository;

/**
 * Registro de las notificaciones de cita (la inicial y las reprogramaciones) y de la respuesta del paciente.
 * Los fallos de Kafka o del correo quedan registrados como ERROR y nunca bloquean el flujo principal.
 */
@Service
public class EmailEnvioService {

    private static final Logger log = LoggerFactory.getLogger(EmailEnvioService.class);
    private static final int MAX_DETALLE = 2000;

    private final EmailEnvioRepository repository;
    private final EmailKafkaProducer producer;
    private final MetricasProceso metricas;
    private final long diasValidezEnlace;
    private final long horasMinimasRecordatorio;

    public EmailEnvioService(EmailEnvioRepository repository, EmailKafkaProducer producer, MetricasProceso metricas,
                             @Value("${app.tokens.cita-dias:7}") long diasValidezEnlace,
                             @Value("${app.recordatorios.minimo-horas:24}") long horasMinimasRecordatorio) {
        this.repository = repository;
        this.producer = producer;
        this.metricas = metricas;
        this.diasValidezEnlace = diasValidezEnlace;
        this.horasMinimasRecordatorio = horasMinimasRecordatorio;
    }

    /**
     * Crea el registro PENDIENTE con un token UUID y publica el evento en Kafka. Mejora 11: si el médico indicó la fecha
     * de la cita, la invitación la incluye (con su archivo de calendario).
     */
    public EmailEnvio registrarYPublicar(Long processInstanceId, EvaluacionMedica evaluacion) {
        return crearYPublicar(processInstanceId, evaluacion, ReglasFormularios.fechaHora(evaluacion.getFechaCitaFisio()),
                null);
    }

    /** Mejora 11: invitación con fecha de ese enlace, si no se ha sustituido por otra propuesta. */
    @Transactional(readOnly = true)
    public Optional<EmailEnvio> citaConFecha(String tokenRespuesta) {
        if (tokenRespuesta == null || tokenRespuesta.isBlank()) {
            return Optional.empty();
        }
        return repository.findByTokenRespuesta(tokenRespuesta)
                .filter(envio -> envio.getTipo() == TipoNotificacion.CITA && !envio.isRevocado()
                        && envio.getFechaCita() != null);
    }

    /** Número de la propuesta dentro de su instancia (0 = invitación inicial; las siguientes son reprogramaciones). */
    @Transactional(readOnly = true)
    public int secuenciaCita(EmailEnvio envio) {
        return (int) repository.citasDeLaInstancia(envio.getProcessInstanceId()).stream()
                .filter(otra -> otra.getId() < envio.getId())
                .count();
    }

    /**
     * Nueva propuesta de cita tras completar la tarea "Reprogramar cita": los enlaces anteriores de la
     * instancia dejan de valer (revocados) y se notifica al paciente la fecha propuesta.
     */
    public EmailEnvio reprogramar(Long processInstanceId, EvaluacionMedica evaluacion, LocalDateTime fechaCita,
                                  String observaciones) {
        revocarAnteriores(processInstanceId);
        return crearYPublicar(processInstanceId, evaluacion, fechaCita, observaciones);
    }

    private EmailEnvio crearYPublicar(Long processInstanceId, EvaluacionMedica evaluacion, LocalDateTime fechaCita,
                                      String observaciones) {
        EmailEnvio envio = nueva(processInstanceId, evaluacion, TipoNotificacion.CITA);
        envio.setFechaCita(fechaCita);
        envio.setObservacionesCita(observaciones);
        envio.setFechaExpiracion(envio.getFechaCreacion().plusDays(diasValidezEnlace));
        EmailEnvio guardado = repository.save(envio);
        publicar(guardado);
        return guardado;
    }

    /**
     * Mejora 13.6: correo al paciente con el enlace al resumen recién publicado, por el mismo canal
     * (Kafka + SMTP, con reintentos). La validez del enlace la decide resumen-api (caducidad y revocación).
     */
    public EmailEnvio notificarResumen(Long processInstanceId, EvaluacionMedica evaluacion, String tokenResumen) {
        EmailEnvio envio = nueva(processInstanceId, evaluacion, TipoNotificacion.RESUMEN);
        envio.setTokenResumen(tokenResumen);
        EmailEnvio guardado = repository.save(envio);
        publicar(guardado);
        return guardado;
    }

    /**
     * Registro PENDIENTE con un token UUID. En las notificaciones RESUMEN el token de respuesta solo
     * identifica el registro: no se envía al paciente ni sirve para responder.
     */
    private static EmailEnvio nueva(Long processInstanceId, EvaluacionMedica evaluacion, TipoNotificacion tipo) {
        EmailEnvio envio = new EmailEnvio();
        envio.setTipo(tipo);
        envio.setProcessInstanceId(processInstanceId);
        envio.setNombrePaciente(evaluacion.getNombre());
        envio.setApellidosPaciente(evaluacion.getApellidos());
        envio.setEmailDestino(evaluacion.getEmail());
        envio.setEstadoEnvio(EstadoEnvio.PENDIENTE);
        envio.setEstadoRespuesta(EstadoRespuesta.PENDIENTE_RESPUESTA);
        envio.setTokenRespuesta(UUID.randomUUID().toString());
        envio.setFechaCreacion(LocalDateTime.now());
        return envio;
    }

    /**
     * Mejora 9: recordatorio de la cita (mensaje RecordatorioCita del temporizador del proceso). Se reenvía la última
     * invitación de la instancia, con sus mismos enlaces, solo si sigue sin respuesta, con los enlaces vigentes y
     * entregada hace al menos app.recordatorios.minimo-horas (una propuesta recién reprogramada no se recuerda).
     * Devuelve la notificación recordada, o vacío si no hacía falta.
     */
    @Transactional(readOnly = true)
    public Optional<EmailEnvio> recordar(Long processInstanceId) {
        Optional<EmailEnvio> ultima = ultimaNotificacion(processInstanceId);
        LocalDateTime ahora = LocalDateTime.now();
        if (ultima.isEmpty() || ultima.get().getEstadoRespuesta() != EstadoRespuesta.PENDIENTE_RESPUESTA
                || ultima.get().isRevocado() || ultima.get().isCaducado(ahora)
                || ultima.get().getEstadoEnvio() != EstadoEnvio.ENVIADO || ultima.get().getFechaEnvio() == null
                || ultima.get().getFechaEnvio().isAfter(ahora.minusHours(horasMinimasRecordatorio))) {
            return Optional.empty();
        }
        EmailEnvio envio = ultima.get();
        try {
            producer.publicar(new EventoEmail(envio.getNombrePaciente(), envio.getApellidosPaciente(),
                    envio.getEmailDestino(), envio.getId(), envio.getTokenRespuesta(), true))
                    .whenComplete((resultado, error) -> {
                        if (error != null) {
                            log.warn("No se pudo publicar el recordatorio de la notificación {}: {}", envio.getId(),
                                    error.getMessage());
                        }
                    });
        } catch (RuntimeException e) {
            log.warn("No se pudo publicar el recordatorio de la notificación {}: {}", envio.getId(), e.getMessage());
            return Optional.empty();
        }
        return ultima;
    }

    /** Se ha entregado un recordatorio de la invitación. */
    @Transactional
    public void registrarRecordatorio(Long emailEnvioId) {
        repository.findById(emailEnvioId).ifPresent(envio -> envio.setRecordatorios(envio.getRecordatorios() + 1));
    }

    /** Publica el evento de la notificación; un fallo de Kafka la deja en ERROR (la reintenta ReintentoNotificaciones). */
    private void publicar(EmailEnvio envio) {
        EventoEmail evento = new EventoEmail(envio.getNombrePaciente(), envio.getApellidosPaciente(),
                envio.getEmailDestino(), envio.getId(), envio.getTokenRespuesta());
        try {
            producer.publicar(evento).whenComplete((resultado, error) -> {
                if (error != null) {
                    marcarError(envio.getId(), "No se pudo publicar el evento en Kafka: " + error.getMessage());
                } else {
                    log.info("Evento de notificación {} publicado en el tópico emails", envio.getId());
                }
            });
        } catch (RuntimeException e) {
            marcarError(envio.getId(), "No se pudo publicar el evento en Kafka: " + e.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public Optional<EmailEnvio> buscar(Long emailEnvioId) {
        return repository.findById(emailEnvioId);
    }

    /** Última notificación de cita de la instancia (la vigente para el paciente). */
    @Transactional(readOnly = true)
    public Optional<EmailEnvio> ultimaNotificacion(Long processInstanceId) {
        return repository.citasDeLaInstancia(processInstanceId).stream().findFirst();
    }

    /** Solicitudes de nueva cita, cancelaciones y ausencias cuya señal no ha llegado aún a KIE Server. */
    @Transactional(readOnly = true)
    public List<EmailEnvio> solicitudesSinSenal() {
        return repository.findByEstadoRespuestaInAndFechaSenalIsNullOrderByIdAsc(EnumSet.of(
                EstadoRespuesta.SOLICITA_NUEVA_CITA, EstadoRespuesta.CANCELADA, EstadoRespuesta.NO_ACUDIO));
    }

    /**
     * Mejora 10: el paciente confirmó la cita pero no acudió. La última invitación pasa a NO_ACUDIO (la evaluación
     * física vuelve a quedar en espera de una cita confirmada). Vacío si la última no estaba confirmada.
     */
    @Transactional
    public Optional<EmailEnvio> registrarAusencia(Long processInstanceId) {
        return ultimaNotificacion(processInstanceId)
                .filter(envio -> envio.getEstadoRespuesta() == EstadoRespuesta.CONFIRMADO && !envio.isRevocado())
                .map(envio -> {
                    envio.setEstadoRespuesta(EstadoRespuesta.NO_ACUDIO);
                    envio.setFechaRespuesta(LocalDateTime.now());
                    return repository.save(envio);
                });
    }

    /** Mejora 10: caso cerrado. Los enlaces de las invitaciones de la instancia dejan de valer. */
    @Transactional
    public void revocarCitas(Long processInstanceId) {
        revocarAnteriores(processInstanceId);
    }

    private void revocarAnteriores(Long processInstanceId) {
        for (EmailEnvio anterior : repository.citasDeLaInstancia(processInstanceId)) {
            if (!anterior.isRevocado()) {
                anterior.setRevocado(true);
                repository.save(anterior);
            }
        }
    }

    /** true si esta llamada se queda con el envío de la señal (ninguna otra lo ha hecho ni lo está haciendo). */
    @Transactional
    public boolean reservarSenal(Long emailEnvioId) {
        return repository.reservarSenal(emailEnvioId, LocalDateTime.now()) == 1;
    }

    /** La señal no se pudo entregar: queda pendiente para el siguiente reintento. */
    @Transactional
    public void liberarSenal(Long emailEnvioId) {
        repository.liberarSenal(emailEnvioId);
    }

    /** Un envío SMTP ha fallado y Kafka lo reintentará: se cuenta el intento y se guarda el motivo. */
    @Transactional
    public void registrarIntentoFallido(Long emailEnvioId, String detalle) {
        repository.findById(emailEnvioId).ifPresent(envio -> {
            envio.setIntentos(envio.getIntentos() + 1);
            envio.setErrorDetalle(recortar(detalle));
        });
    }

    /**
     * Vuelve a publicar las notificaciones en ERROR (Kafka o SMTP caídos) que siguen vigentes (sin revocar
     * ni caducar) y no han agotado las republicaciones. Devuelve cuántas se han republicado.
     */
    public int reintentarFallidas(int maxRepublicaciones) {
        LocalDateTime ahora = LocalDateTime.now();
        int republicadas = 0;
        for (EmailEnvio envio : repository.findByEstadoEnvioOrderByIdAsc(EstadoEnvio.ERROR)) {
            if (envio.isRevocado() || envio.isCaducado(ahora) || envio.getRepublicaciones() >= maxRepublicaciones) {
                continue;
            }
            envio.setRepublicaciones(envio.getRepublicaciones() + 1);
            envio.setEstadoEnvio(EstadoEnvio.PENDIENTE);
            publicar(repository.save(envio));
            republicadas++;
        }
        return republicadas;
    }

    @Transactional
    public void marcarEnviado(Long emailEnvioId) {
        repository.findById(emailEnvioId).ifPresent(envio -> {
            envio.setEstadoEnvio(EstadoEnvio.ENVIADO);
            envio.setFechaEnvio(LocalDateTime.now());
            envio.setErrorDetalle(null);
            repository.save(envio);
            metricas.notificacion(envio.getTipo(), EstadoEnvio.ENVIADO);
        });
    }

    @Transactional
    public void marcarError(Long emailEnvioId, String detalle) {
        log.warn("Notificación {} en estado ERROR: {}", emailEnvioId, detalle);
        repository.findById(emailEnvioId).ifPresent(envio -> {
            envio.setEstadoEnvio(EstadoEnvio.ERROR);
            envio.setErrorDetalle(recortar(detalle));
            repository.save(envio);
            metricas.notificacion(envio.getTipo(), EstadoEnvio.ERROR);
        });
    }

    /**
     * Registra la respuesta del paciente. El enlace es de un solo uso (repetir la misma respuesta es
     * inocuo), caduca a los app.tokens.cita-dias días y deja de valer si se sustituye por otra propuesta.
     */
    @Transactional
    public RespuestaCita registrarRespuesta(String tokenRespuesta, EstadoRespuesta respuesta) {
        if (tokenRespuesta == null || tokenRespuesta.isBlank()) {
            return RespuestaCita.de(RespuestaCita.Resultado.NO_EXISTE);
        }
        Optional<EmailEnvio> encontrado = repository.findByTokenRespuesta(tokenRespuesta);
        if (encontrado.isEmpty()) {
            return RespuestaCita.de(RespuestaCita.Resultado.NO_EXISTE);
        }
        EmailEnvio envio = encontrado.get();
        if (envio.getTipo() != TipoNotificacion.CITA) {
            return RespuestaCita.de(RespuestaCita.Resultado.NO_EXISTE);
        }
        if (envio.isRevocado()) {
            return new RespuestaCita(RespuestaCita.Resultado.REVOCADA, envio);
        }
        if (envio.isCaducado(LocalDateTime.now())) {
            return new RespuestaCita(RespuestaCita.Resultado.CADUCADA, envio);
        }
        if (envio.getEstadoRespuesta() != EstadoRespuesta.PENDIENTE_RESPUESTA) {
            return new RespuestaCita(envio.getEstadoRespuesta() == respuesta
                    ? RespuestaCita.Resultado.REGISTRADA : RespuestaCita.Resultado.YA_RESPONDIDA, envio);
        }
        envio.setEstadoRespuesta(respuesta);
        envio.setFechaRespuesta(LocalDateTime.now());
        return new RespuestaCita(RespuestaCita.Resultado.REGISTRADA, repository.save(envio));
    }

    private static String recortar(String detalle) {
        String texto = detalle == null ? "Error desconocido" : detalle;
        return texto.length() > MAX_DETALLE ? texto.substring(0, MAX_DETALLE) : texto;
    }

    /** true solo si la última notificación de cita de la instancia tiene la respuesta CONFIRMADO. */
    @Transactional(readOnly = true)
    public boolean pacienteHaConfirmado(Long processInstanceId) {
        return ultimaNotificacion(processInstanceId)
                .map(envio -> envio.getEstadoRespuesta() == EstadoRespuesta.CONFIRMADO)
                .orElse(false);
    }
}

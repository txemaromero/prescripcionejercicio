package es.prescripcionejercicio.web;

import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import es.prescripcionejercicio.entity.EstadoRespuesta;
import es.prescripcionejercicio.model.CitaEmailRequest;
import es.prescripcionejercicio.model.RespuestaCita;
import es.prescripcionejercicio.service.AuditoriaService;
import es.prescripcionejercicio.service.CalendarioCitas;
import es.prescripcionejercicio.service.EmailEnvioService;
import es.prescripcionejercicio.service.ReprogramacionService;

/** Enlaces públicos del correo: el paciente confirma la cita o solicita una nueva (sin cuenta, con token). */
@Controller
public class EmailRespuestaController {

    private final EmailEnvioService emailEnvioService;
    private final AuditoriaService auditoriaService;
    private final ReprogramacionService reprogramacionService;
    private final CalendarioCitas calendarioCitas;

    public EmailRespuestaController(EmailEnvioService emailEnvioService, AuditoriaService auditoriaService,
                                    ReprogramacionService reprogramacionService, CalendarioCitas calendarioCitas) {
        this.emailEnvioService = emailEnvioService;
        this.auditoriaService = auditoriaService;
        this.reprogramacionService = reprogramacionService;
        this.calendarioCitas = calendarioCitas;
    }

    /** Mejora 11: archivo de calendario de la cita (si tiene fecha y el enlace no se ha sustituido por otro). */
    @GetMapping("/respuesta/cita.ics")
    public ResponseEntity<byte[]> calendario(@RequestParam(required = false) String token) {
        return emailEnvioService.citaConFecha(token)
                .map(envio -> ResponseEntity.ok()
                        .contentType(MediaType.parseMediaType(CalendarioCitas.TIPO))
                        .cacheControl(CacheControl.noStore())
                        .header(HttpHeaders.CONTENT_DISPOSITION,
                                ContentDisposition.attachment().filename(CalendarioCitas.NOMBRE).build().toString())
                        .body(calendarioCitas.generar(
                                CitaEmailRequest.desde(envio, emailEnvioService.secuenciaCita(envio)))))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/respuesta/confirmar")
    public String confirmar(@RequestParam(required = false) String token, Model model, HttpServletResponse response) {
        return responder(token, EstadoRespuesta.CONFIRMADO, model, response);
    }

    @GetMapping("/respuesta/nueva-cita")
    public String solicitarNuevaCita(@RequestParam(required = false) String token, Model model,
                                     HttpServletResponse response) {
        return responder(token, EstadoRespuesta.SOLICITA_NUEVA_CITA, model, response);
    }

    /** Mejora 10: el paciente no podrá acudir y cancela la cita; fisio1 propone otra fecha o cierra el caso. */
    @GetMapping("/respuesta/cancelar")
    public String cancelar(@RequestParam(required = false) String token, Model model, HttpServletResponse response) {
        return responder(token, EstadoRespuesta.CANCELADA, model, response);
    }

    private String responder(String token, EstadoRespuesta respuesta, Model model, HttpServletResponse response) {
        RespuestaCita resultado = emailEnvioService.registrarRespuesta(token, respuesta);
        auditoriaService.registrar(AuditoriaService.PACIENTE, "RESPUESTA_CITA", respuesta + " -> " + resultado.resultado()
                + (resultado.envio() != null ? " (notificación " + resultado.envio().getId() + ")" : ""),
                resultado.envio() != null ? resultado.envio().getProcessInstanceId() : null);
        model.addAttribute("valido", resultado.resultado() == RespuestaCita.Resultado.REGISTRADA);
        if (resultado.envio() != null) {
            model.addAttribute("nombre", resultado.envio().getNombrePaciente());
        }
        switch (resultado.resultado()) {
            case NO_EXISTE -> {
                response.setStatus(HttpStatus.NOT_FOUND.value());
                model.addAttribute("titulo", "Enlace no válido");
                model.addAttribute("mensaje", "El enlace utilizado no es válido o ya no está disponible. "
                        + "Contacta con el centro para gestionar tu cita.");
            }
            case CADUCADA -> {
                response.setStatus(HttpStatus.GONE.value());
                model.addAttribute("titulo", "Enlace caducado");
                model.addAttribute("mensaje", "El plazo para responder a esta cita ha terminado. "
                        + "Contacta con el centro para recibir una nueva propuesta.");
            }
            case REVOCADA -> {
                response.setStatus(HttpStatus.GONE.value());
                model.addAttribute("titulo", "Enlace sustituido");
                model.addAttribute("mensaje", "Te hemos enviado una propuesta de cita más reciente. "
                        + "Utiliza el enlace del último correo recibido.");
            }
            case YA_RESPONDIDA -> {
                response.setStatus(HttpStatus.CONFLICT.value());
                model.addAttribute("titulo", "Ya has respondido");
                model.addAttribute("mensaje", "Ya registramos tu respuesta a esta cita. Si necesitas cambiarla, "
                        + "contacta con el centro.");
            }
            case REGISTRADA -> {
                if (respuesta == EstadoRespuesta.CONFIRMADO) {
                    model.addAttribute("titulo", "Cita confirmada");
                    model.addAttribute("mensaje", "Gracias por confirmar tu cita de revisión con fisioterapia. "
                            + "El fisioterapeuta ya puede realizar tu evaluación física.");
                    if (resultado.envio().getFechaCita() != null) {
                        model.addAttribute("calendario", "/respuesta/cita.ics?token=" + token);
                    }
                } else if (respuesta == EstadoRespuesta.CANCELADA) {
                    reprogramacionService.solicitar(resultado.envio());
                    model.addAttribute("titulo", "Cita cancelada");
                    model.addAttribute("mensaje", "Hemos cancelado tu cita. El centro te enviará una nueva propuesta "
                            + "o se pondrá en contacto contigo.");
                } else {
                    // Abre el subproceso de reprogramación (una sola vez; si KIE no responde, se reintenta)
                    reprogramacionService.solicitar(resultado.envio());
                    model.addAttribute("titulo", "Solicitud de nueva cita registrada");
                    model.addAttribute("mensaje", "Hemos registrado tu solicitud de una nueva cita. "
                            + "Recibirás un correo con una nueva propuesta de fecha.");
                }
            }
        }
        return "respuesta";
    }
}

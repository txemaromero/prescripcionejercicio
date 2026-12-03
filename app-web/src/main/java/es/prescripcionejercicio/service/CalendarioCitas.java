package es.prescripcionejercicio.service;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import es.prescripcionejercicio.model.CitaEmailRequest;

/**
 * Mejora 11: archivo de calendario (iCalendar, RFC 5545) de una cita con fecha. El evento tiene un UID fijo por
 * instancia del proceso y SEQUENCE = número de la propuesta, así que una propuesta nueva sustituye a la anterior en
 * el calendario del paciente. Las horas van en UTC (sin bloque VTIMEZONE), convertidas desde app.citas.zona.
 */
@Component
public class CalendarioCitas {

    public static final String TIPO = "text/calendar; charset=UTF-8; method=PUBLISH";
    public static final String NOMBRE = "cita.ics";

    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");
    private static final String FIN = "\r\n";

    private final Clock reloj;
    private final ZoneId zona;
    private final Duration duracion;
    private final String lugar;
    private final String baseUrl;

    public CalendarioCitas(Clock reloj, @Value("${app.citas.zona:Europe/Madrid}") String zona,
                           @Value("${app.citas.duracion-minutos:45}") long minutos,
                           @Value("${app.citas.lugar:Unidad de fisioterapia}") String lugar,
                           @Value("${app.base-url:http://localhost:9090}") String baseUrl) {
        this.reloj = reloj;
        this.zona = ZoneId.of(zona);
        this.duracion = Duration.ofMinutes(minutos);
        this.lugar = lugar;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    /** Contenido del archivo; la cita debe tener fecha. */
    public byte[] generar(CitaEmailRequest cita) {
        if (cita.fechaCita() == null) {
            throw new IllegalArgumentException("La cita no tiene fecha");
        }
        Instant inicio = cita.fechaCita().atZone(zona).toInstant();
        String descripcion = (cita.observaciones() != null && !cita.observaciones().isBlank()
                ? "Observaciones del centro: " + cita.observaciones().strip() + "\n" : "")
                + "Confirmar la cita: " + baseUrl + "/respuesta/confirmar?token=" + cita.tokenRespuesta() + "\n"
                + "Pedir otra fecha: " + baseUrl + "/respuesta/nueva-cita?token=" + cita.tokenRespuesta() + "\n"
                + "No podré acudir: " + baseUrl + "/respuesta/cancelar?token=" + cita.tokenRespuesta();
        StringBuilder ics = new StringBuilder();
        linea(ics, "BEGIN:VCALENDAR");
        linea(ics, "VERSION:2.0");
        linea(ics, "PRODID:-//Prescripcion de ejercicio//Citas//ES");
        linea(ics, "CALSCALE:GREGORIAN");
        linea(ics, "METHOD:PUBLISH");
        linea(ics, "BEGIN:VEVENT");
        linea(ics, "UID:cita-" + cita.processInstanceId() + "@prescripcion-ejercicio");
        linea(ics, "SEQUENCE:" + cita.secuencia());
        linea(ics, "DTSTAMP:" + UTC.format(LocalDateTime.ofInstant(reloj.instant(), ZoneOffset.UTC)));
        linea(ics, "DTSTART:" + UTC.format(LocalDateTime.ofInstant(inicio, ZoneOffset.UTC)));
        linea(ics, "DTEND:" + UTC.format(LocalDateTime.ofInstant(inicio.plus(duracion), ZoneOffset.UTC)));
        linea(ics, "SUMMARY:" + texto("Revisión con fisioterapia"));
        linea(ics, "LOCATION:" + texto(lugar));
        linea(ics, "DESCRIPTION:" + texto(descripcion));
        linea(ics, "STATUS:CONFIRMED");
        linea(ics, "END:VEVENT");
        linea(ics, "END:VCALENDAR");
        return ics.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** Escapado de los valores TEXT (RFC 5545, 3.3.11). */
    static String texto(String valor) {
        return valor.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,")
                .replace("\r\n", "\\n").replace("\n", "\\n");
    }

    /** Añade la línea plegada a 75 octetos (las continuaciones empiezan por un espacio). */
    static void linea(StringBuilder ics, String contenido) {
        int octetos = 0;
        int limite = 75;
        for (int i = 0; i < contenido.length(); ) {
            int punto = contenido.codePointAt(i);
            String caracter = new String(Character.toChars(punto));
            int tamano = caracter.getBytes(StandardCharsets.UTF_8).length;
            if (octetos + tamano > limite) {
                ics.append(FIN).append(' ');
                octetos = 1;
                limite = 75;
            }
            ics.append(caracter);
            octetos += tamano;
            i += Character.charCount(punto);
        }
        ics.append(FIN);
    }
}

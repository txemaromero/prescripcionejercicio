package es.prescripcionejercicio;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import jakarta.mail.BodyPart;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.MimeMessage;

/** Lectura de los correos MIME (cita con archivo de calendario) en las pruebas. */
public final class CorreosPrueba {

    private CorreosPrueba() {
    }

    /** Texto plano del correo. */
    public static String texto(MimeMessage mensaje) {
        StringBuilder texto = new StringBuilder();
        recorrer(mensaje, texto, new LinkedHashMap<>());
        return texto.toString();
    }

    /** Adjuntos del correo: nombre → [tipo, contenido en UTF-8]. */
    public static Map<String, String[]> adjuntos(MimeMessage mensaje) {
        Map<String, String[]> adjuntos = new LinkedHashMap<>();
        recorrer(mensaje, new StringBuilder(), adjuntos);
        return adjuntos;
    }

    private static void recorrer(Part parte, StringBuilder texto, Map<String, String[]> adjuntos) {
        try {
            if (parte.getContent() instanceof Multipart multiparte) {
                for (int i = 0; i < multiparte.getCount(); i++) {
                    BodyPart hija = multiparte.getBodyPart(i);
                    recorrer(hija, texto, adjuntos);
                }
            } else if (parte.getFileName() != null) {
                // Tipo del DataHandler: la cabecera Content-Type solo se escribe al enviar el mensaje
                adjuntos.put(parte.getFileName(), new String[] {parte.getDataHandler().getContentType(),
                        new String(parte.getInputStream().readAllBytes(), StandardCharsets.UTF_8)});
            } else if (parte.isMimeType("text/plain")) {
                texto.append(parte.getContent());
            }
        } catch (MessagingException | IOException e) {
            throw new IllegalStateException("Correo ilegible", e);
        }
    }
}

package es.prescripcionejercicio.service;

import org.springframework.stereotype.Component;

/**
 * Cantidad seguida del sustantivo en singular o en plural: «1 sesión», «3 sesiones», «0 días». En las plantillas,
 * {@code ${@plural.texto(n, 'sesión', 'sesiones')}}.
 */
@Component("plural")
public class Plural {

    /** Sin cantidad (dato que falta), «—». */
    public static String de(Number cantidad, String singular, String plural) {
        if (cantidad == null) {
            return "—";
        }
        return cantidad + " " + (cantidad.longValue() == 1 ? singular : plural);
    }

    /** Para las plantillas (expresión sobre el bean «plural»). */
    public String texto(Number cantidad, String singular, String plural) {
        return de(cantidad, singular, plural);
    }
}

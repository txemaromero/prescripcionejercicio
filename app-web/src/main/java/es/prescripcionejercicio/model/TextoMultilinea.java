package es.prescripcionejercicio.model;

import java.util.Arrays;
import java.util.List;

/** Los ejercicios seleccionados se guardan como texto, un nombre por línea. */
public final class TextoMultilinea {

    private TextoMultilinea() {
    }

    public static List<String> lineas(String texto) {
        if (texto == null || texto.isBlank()) {
            return List.of();
        }
        return Arrays.stream(texto.split("\\R")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
}

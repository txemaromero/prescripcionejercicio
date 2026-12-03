package es.prescripcionejercicio.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Cantidades en las pantallas y el PDF: «1 sesión», nunca «1 sesiones». */
class PluralTest {

    @Test
    void singularSoloConUno() {
        assertThat(Plural.de(1, "sesión", "sesiones")).isEqualTo("1 sesión");
        assertThat(Plural.de(0, "sesión", "sesiones")).isEqualTo("0 sesiones");
        assertThat(Plural.de(6, "prevista", "previstas")).isEqualTo("6 previstas");
        assertThat(Plural.de(1L, "día", "días")).isEqualTo("1 día");
    }

    @Test
    void sinCantidadUnGuion() {
        assertThat(Plural.de(null, "semana", "semanas")).isEqualTo("—");
        assertThat(new Plural().texto(1, "semana", "semanas")).isEqualTo("1 semana");
    }
}

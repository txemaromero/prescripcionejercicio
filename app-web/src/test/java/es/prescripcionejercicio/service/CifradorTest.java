package es.prescripcionejercicio.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;

import org.junit.jupiter.api.Test;

/** Cifrado AES-256-GCM de los datos personales y huella del email. */
class CifradorTest {

    private static final String CLAVE = Base64.getEncoder().encodeToString(new byte[32]);
    private static final String OTRA_CLAVE = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes());

    private final Cifrador cifrador = new Cifrador(CLAVE);

    @Test
    void cifraYDescifraSinDejarElTextoALaVista() {
        String cifrado = cifrador.cifrar("Lucía Martínez García");
        assertThat(cifrado).startsWith(Cifrador.PREFIJO).doesNotContain("Lucía");
        assertThat(cifrador.descifrar(cifrado)).isEqualTo("Lucía Martínez García");
    }

    @Test
    void elMismoTextoSeCifraDistintoCadaVez() {
        assertThat(cifrador.cifrar("paciente@example.com")).isNotEqualTo(cifrador.cifrar("paciente@example.com"));
    }

    @Test
    void losValoresSinCifrarYLosNulosSeDevuelvenTalCual() {
        assertThat(cifrador.descifrar("dato anterior al cifrado")).isEqualTo("dato anterior al cifrado");
        assertThat(cifrador.cifrar(null)).isNull();
        assertThat(cifrador.descifrar(null)).isNull();
    }

    @Test
    void otraClaveNoPuedeDescifrar() {
        String cifrado = cifrador.cifrar("dato");
        assertThatThrownBy(() -> new Cifrador(OTRA_CLAVE).descifrar(cifrado)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void laHuellaDelEmailEsEstableYNoDependeDeMayusculasNiEspacios() {
        assertThat(cifrador.huella(" Paciente@Example.com ")).isEqualTo(cifrador.huella("paciente@example.com"))
                .hasSize(64).doesNotContain("paciente");
        assertThat(cifrador.huella("otro@example.com")).isNotEqualTo(cifrador.huella("paciente@example.com"));
        assertThat(new Cifrador(OTRA_CLAVE).huella("paciente@example.com"))
                .isNotEqualTo(cifrador.huella("paciente@example.com"));
    }

    @Test
    void sinUnaClaveDe32BytesNoArranca() {
        assertThatThrownBy(() -> new Cifrador("")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 bytes");
        assertThatThrownBy(() -> new Cifrador("no es base64!")).isInstanceOf(IllegalStateException.class);
    }
}

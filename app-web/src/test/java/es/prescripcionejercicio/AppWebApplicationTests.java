package es.prescripcionejercicio;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import es.prescripcionejercicio.web.UiController;

import static org.assertj.core.api.Assertions.assertThat;

/** El contexto arranca sin infraestructura externa (perfil test). */
class AppWebApplicationTests extends PruebaWebBase {

    @Autowired
    private UiController uiController;

    @Test
    void contextLoads() {
        assertThat(uiController).isNotNull();
    }
}

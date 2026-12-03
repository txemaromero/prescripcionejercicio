package es.prescripcionejercicio.prueba;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Mejora 20: aplicación Spring Boot con el motor de procesos de Apache KIE 10.2 y el BPMN del proyecto. */
@SpringBootApplication(scanBasePackages = { "org.kie.kogito.**", "es.prescripcionejercicio.**" })
public class AplicacionPrueba {

    public static void main(String[] args) {
        SpringApplication.run(AplicacionPrueba.class, args);
    }
}

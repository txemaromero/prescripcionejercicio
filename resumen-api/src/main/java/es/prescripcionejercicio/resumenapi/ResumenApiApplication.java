package es.prescripcionejercicio.resumenapi;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Servicio REST independiente que almacena y recupera los resúmenes de entrenamiento. */
@SpringBootApplication
@EnableScheduling
public class ResumenApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(ResumenApiApplication.class, args);
    }
}

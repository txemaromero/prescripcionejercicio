package es.prescripcionejercicio.resumenapi.entity;

import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;

import es.prescripcionejercicio.resumenapi.service.Cifrador;

/** Mantiene la huella del email del paciente, que permite localizar sus resúmenes sin descifrarlos. */
public class HuellaEmail {

    private final Cifrador cifrador;

    public HuellaEmail(Cifrador cifrador) {
        this.cifrador = cifrador;
    }

    @PrePersist
    @PreUpdate
    void calcular(ResumenEntrenamiento resumen) {
        resumen.setEmailHash(cifrador.huella(resumen.getEmailPaciente()));
    }
}

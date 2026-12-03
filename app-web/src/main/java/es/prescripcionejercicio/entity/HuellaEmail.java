package es.prescripcionejercicio.entity;

import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;

import es.prescripcionejercicio.service.Cifrador;

/** Mantiene la huella del email del paciente, que permite localizar sus datos sin descifrarlos. */
public class HuellaEmail {

    private final Cifrador cifrador;

    public HuellaEmail(Cifrador cifrador) {
        this.cifrador = cifrador;
    }

    @PrePersist
    @PreUpdate
    void calcular(EmailEnvio envio) {
        envio.setEmailHash(cifrador.huella(envio.getEmailDestino()));
    }
}

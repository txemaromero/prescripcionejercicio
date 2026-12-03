package es.prescripcionejercicio.resumenapi.service;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.resumenapi.dto.ResumenTitular;
import es.prescripcionejercicio.resumenapi.repository.ResumenEntrenamientoRepository;

/** Derechos del paciente sobre sus resúmenes, localizados por la huella del email (sin descifrar nada). */
@Service
public class PrivacidadService {

    private static final Logger log = LoggerFactory.getLogger(PrivacidadService.class);

    private final ResumenEntrenamientoRepository repository;
    private final Cifrador cifrador;

    public PrivacidadService(ResumenEntrenamientoRepository repository, Cifrador cifrador) {
        this.repository = repository;
        this.cifrador = cifrador;
    }

    @Transactional(readOnly = true)
    public List<ResumenTitular> consultar(String email) {
        return repository.findByEmailHashOrderByFechaCreacionAscIdAsc(cifrador.huella(email)).stream()
                .map(ResumenTitular::desde)
                .toList();
    }

    public int suprimir(String email) {
        int borrados = repository.borrarPorHuella(cifrador.huella(email));
        log.info("Derecho de supresión: {} resumen(es) borrado(s)", borrados);
        return borrados;
    }
}

package es.prescripcionejercicio.resumenapi.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import es.prescripcionejercicio.resumenapi.service.Cifrador;

/** Cifra el atributo al guardarlo y lo descifra al leerlo (Hibernate lo crea con Spring, que inyecta el Cifrador). */
@Converter
public class DatoCifrado implements AttributeConverter<String, String> {

    private final Cifrador cifrador;

    public DatoCifrado(Cifrador cifrador) {
        this.cifrador = cifrador;
    }

    @Override
    public String convertToDatabaseColumn(String valor) {
        return cifrador.cifrar(valor);
    }

    @Override
    public String convertToEntityAttribute(String valor) {
        return cifrador.descifrar(valor);
    }
}

package es.prescripcionejercicio.service;

/** Acceso de las pruebas a la detección del formato de imagen (de paquete en MultimediaEjercicios). */
public final class MultimediaPrueba {

    private MultimediaPrueba() {
    }

    public static String tipo(byte[] contenido) {
        return MultimediaEjercicios.tipoDe(contenido);
    }
}

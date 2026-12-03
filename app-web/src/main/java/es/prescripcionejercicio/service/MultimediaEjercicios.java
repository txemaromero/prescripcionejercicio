package es.prescripcionejercicio.service;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.prescripcionejercicio.entity.Ejercicio;
import es.prescripcionejercicio.entity.EjercicioImagen;
import es.prescripcionejercicio.repository.EjercicioImagenRepository;
import es.prescripcionejercicio.repository.EjercicioRepository;

/**
 * Mejora 12: imagen y vídeo de cada ejercicio del catálogo, para que el paciente vea cómo se hace. La imagen (PNG,
 * JPEG o WebP, reconocida por su contenido y no por el nombre del archivo) se guarda en la base de datos; el vídeo
 * es un enlace https (plataforma de vídeo o servidor del centro).
 */
@Service
public class MultimediaEjercicios {

    public record Imagen(String tipo, byte[] contenido, int version) {
    }

    /** Medios de un ejercicio en un entrenamiento publicado (null si no tiene). */
    public record Medios(Long ejercicioId, String imagenRuta, String imagenTipo, String videoUrl) {
    }

    private final EjercicioRepository ejercicios;
    private final EjercicioImagenRepository imagenes;
    private final long maximoBytes;

    public MultimediaEjercicios(EjercicioRepository ejercicios, EjercicioImagenRepository imagenes,
                                @Value("${app.catalogo.imagen-max-kb:2048}") long maximoKb) {
        this.ejercicios = ejercicios;
        this.imagenes = imagenes;
        this.maximoBytes = maximoKb * 1024;
    }

    public long getMaximoKb() {
        return maximoBytes / 1024;
    }

    @Transactional
    public CatalogoService.Resultado guardarImagen(Long id, byte[] contenido) {
        Optional<Ejercicio> ejercicio = ejercicios.findById(id);
        if (ejercicio.isEmpty()) {
            return CatalogoService.Resultado.fallo("El ejercicio no existe.");
        }
        if (contenido == null || contenido.length == 0) {
            return CatalogoService.Resultado.fallo("Elige una imagen.");
        }
        if (contenido.length > maximoBytes) {
            return CatalogoService.Resultado.fallo("La imagen supera el tamaño máximo (" + getMaximoKb() + " KB).");
        }
        String tipo = tipoDe(contenido);
        if (tipo == null) {
            return CatalogoService.Resultado.fallo("Formato no admitido: la imagen debe ser PNG, JPEG o WebP.");
        }
        EjercicioImagen imagen = imagenes.findById(id).orElseGet(() -> new EjercicioImagen(id, contenido));
        imagen.setContenido(contenido);
        imagenes.save(imagen);
        Ejercicio e = ejercicio.get();
        e.setImagenTipo(tipo);
        e.setImagenVersion(e.getImagenVersion() + 1);
        return CatalogoService.Resultado.correcto(e.getNombre());
    }

    /** Nombre del ejercicio, o vacío si no existe. */
    @Transactional
    public Optional<String> borrarImagen(Long id) {
        return ejercicios.findById(id).map(e -> {
            imagenes.findById(id).ifPresent(imagenes::delete);
            e.setImagenTipo(null);
            return e.getNombre();
        });
    }

    /** Guarda el enlace del vídeo; vacío lo quita. */
    @Transactional
    public CatalogoService.Resultado guardarVideo(Long id, String url) {
        Optional<Ejercicio> ejercicio = ejercicios.findById(id);
        if (ejercicio.isEmpty()) {
            return CatalogoService.Resultado.fallo("El ejercicio no existe.");
        }
        String limpia = url == null ? "" : url.strip();
        if (!limpia.isEmpty() && !enlaceValido(limpia)) {
            return CatalogoService.Resultado.fallo(
                    "El enlace del vídeo debe ser una dirección https completa (máximo 500 caracteres).");
        }
        ejercicio.get().setVideoUrl(limpia.isEmpty() ? null : limpia);
        return CatalogoService.Resultado.correcto(ejercicio.get().getNombre());
    }

    @Transactional(readOnly = true)
    public Optional<Imagen> imagen(Long id) {
        return ejercicios.findById(id)
                .filter(Ejercicio::isTieneImagen)
                .flatMap(e -> imagenes.findById(id).map(i -> new Imagen(e.getImagenTipo(), i.getContenido(),
                        e.getImagenVersion())));
    }

    /** Medios de los ejercicios de un entrenamiento, por nombre (el que guarda el resumen publicado). */
    @Transactional(readOnly = true)
    public Map<String, Medios> deEjercicios(List<String> nombres) {
        Map<String, Medios> medios = new LinkedHashMap<>();
        if (nombres == null || nombres.isEmpty()) {
            return medios;
        }
        for (Ejercicio e : ejercicios.findByNombreInOrderByActivoDescIdAsc(nombres)) {
            if ((e.isTieneImagen() || e.getVideoUrl() != null) && !medios.containsKey(e.getNombre())) {
                medios.put(e.getNombre(), new Medios(e.getId(), e.getImagenRuta(), e.getImagenTipo(), e.getVideoUrl()));
            }
        }
        return medios;
    }

    /** Tipo MIME según la firma del contenido; null si no es PNG, JPEG ni WebP. */
    static String tipoDe(byte[] b) {
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G'
                && b[4] == 0x0D && b[5] == 0x0A && b[6] == 0x1A && b[7] == 0x0A) {
            return "image/png";
        }
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return "image/webp";
        }
        return null;
    }

    private static boolean enlaceValido(String url) {
        if (url.length() > 500) {
            return false;
        }
        try {
            URI uri = new URI(url);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && !uri.getHost().isBlank();
        } catch (URISyntaxException e) {
            return false;
        }
    }
}

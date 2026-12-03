package es.prescripcionejercicio.service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.format.DateTimeFormatter;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.lowagie.text.Chunk;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.Image;
import com.lowagie.text.ListItem;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import es.prescripcionejercicio.model.ResumenResponse;

/**
 * Mejora 13.7: PDF del resumen de entrenamiento generado en el servidor (OpenPDF), con los mismos bloques
 * que la página imprimible. Fuente Helvetica estándar (Cp1252: cubre tildes, ñ y signos de apertura).
 * Mejora 12: junto a cada ejercicio, su imagen (PNG o JPEG; OpenPDF no lee WebP) y el enlace de su vídeo.
 */
@Service
public class ResumenPdfService {

    private final MultimediaEjercicios multimedia;

    public ResumenPdfService(MultimediaEjercicios multimedia) {
        this.multimedia = multimedia;
    }

    private static final Color MORADO = new Color(0x6b, 0x3f, 0xb8);
    private static final Color MORADO_OSCURO = new Color(0x4a, 0x27, 0x85);
    private static final Color LILA = new Color(0xec, 0xe3, 0xfb);
    private static final Color TEXTO_SUAVE = new Color(0x5f, 0x5a, 0x6b);
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private static final Font TITULO = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 20, MORADO_OSCURO);
    private static final Font SUBTITULO = FontFactory.getFont(FontFactory.HELVETICA, 12, TEXTO_SUAVE);
    private static final Font SECCION = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 13, MORADO);
    private static final Font ETIQUETA = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, MORADO_OSCURO);
    private static final Font TEXTO = FontFactory.getFont(FontFactory.HELVETICA, 10, Color.BLACK);
    private static final Font NOTA = FontFactory.getFont(FontFactory.HELVETICA_OBLIQUE, 9, TEXTO_SUAVE);

    /** Imagen (si OpenPDF la admite) y enlace del vídeo de un ejercicio, sangrados bajo su nombre. */
    private void anadirMedios(Document documento, MultimediaEjercicios.Medios medio) throws DocumentException {
        if (medio.imagenTipo() != null && !"image/webp".equals(medio.imagenTipo())) {
            multimedia.imagen(medio.ejercicioId()).ifPresent(imagen -> {
                try {
                    Image figura = Image.getInstance(imagen.contenido());
                    figura.scaleToFit(160, 120);
                    figura.setIndentationLeft(12);
                    documento.add(figura);
                } catch (IOException | DocumentException e) {
                    // Imagen ilegible: el PDF se genera igualmente, sin ella
                }
            });
        }
        if (medio.videoUrl() != null) {
            Paragraph video = new Paragraph("Vídeo: " + medio.videoUrl(), NOTA);
            video.setIndentationLeft(12);
            documento.add(video);
        }
    }

    public byte[] generar(ResumenResponse resumen) {
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        Document documento = new Document(PageSize.A4, 50, 50, 50, 50);
        try {
            PdfWriter.getInstance(documento, salida);
            documento.addTitle("Resumen de entrenamiento - " + resumen.getNombrePlan());
            documento.addCreator("Prescripción de ejercicio físico");
            documento.open();

            documento.add(new Paragraph("Resumen de entrenamiento", TITULO));
            Paragraph plan = new Paragraph(texto(resumen.getNombrePlan()), SUBTITULO);
            plan.setSpacingAfter(12);
            documento.add(plan);

            if (resumen.isHayVersionMasReciente()) {
                Paragraph aviso = new Paragraph("Existe una versión más reciente de este plan (versión "
                        + resumen.getUltimaVersion() + "). Sigue las indicaciones de la versión vigente.", NOTA);
                aviso.setSpacingAfter(8);
                documento.add(aviso);
            }

            seccion(documento, "Paciente");
            documento.add(tabla(
                    "Nombre", resumen.getNombrePaciente(),
                    "Apellidos", resumen.getApellidosPaciente(),
                    "Email", resumen.getEmailPaciente()));

            seccion(documento, "Entrenamiento asignado");
            documento.add(tabla(
                    "Plan", resumen.getNombrePlan(),
                    "Versión", resumen.getVersion() + (resumen.getFechaCreacion() != null
                            ? " · publicada el " + resumen.getFechaCreacion().format(FECHA) : ""),
                    "Duración", Plural.de(resumen.getDuracionSemanas(), "semana", "semanas"),
                    "Frecuencia", Plural.de(resumen.getFrecuenciaSemanal(), "día", "días") + " por semana"));

            seccion(documento, "Indicaciones generales");
            documento.add(new Paragraph(texto(resumen.getIndicacionesGenerales()), TEXTO));

            seccion(documento, "Ejercicios seleccionados");
            Map<String, MultimediaEjercicios.Medios> medios = multimedia.deEjercicios(resumen.getListaEjercicios());
            if (resumen.getListaEjercicios().isEmpty()) {
                documento.add(new Paragraph("—", TEXTO));
            }
            for (String ejercicio : resumen.getListaEjercicios()) {
                com.lowagie.text.List lista = new com.lowagie.text.List(false, 12);
                lista.setListSymbol(new Chunk("•  ", TEXTO));
                lista.add(new ListItem(ejercicio, TEXTO));
                documento.add(lista);
                MultimediaEjercicios.Medios medio = medios.get(ejercicio);
                if (medio != null) {
                    anadirMedios(documento, medio);
                }
            }

            seccion(documento, "Observaciones del entrenador");
            documento.add(new Paragraph(texto(resumen.getObservacionesEntrenador()), TEXTO));

            Paragraph pie = new Paragraph("Documento generado a partir del enlace personal del paciente. "
                    + "Datos ficticios de un prototipo.", NOTA);
            pie.setSpacingBefore(24);
            documento.add(pie);
        } catch (DocumentException e) {
            throw new IllegalStateException("No se pudo generar el PDF del resumen", e);
        } finally {
            if (documento.isOpen()) {
                documento.close();
            }
        }
        return salida.toByteArray();
    }

    private static void seccion(Document documento, String titulo) {
        Paragraph parrafo = new Paragraph(titulo, SECCION);
        parrafo.setSpacingBefore(14);
        parrafo.setSpacingAfter(6);
        documento.add(parrafo);
    }

    /** Tabla de dos columnas etiqueta/valor a partir de pares consecutivos. */
    private static PdfPTable tabla(String... pares) {
        PdfPTable tabla = new PdfPTable(new float[] {1, 3});
        tabla.setWidthPercentage(100);
        for (int i = 0; i < pares.length; i += 2) {
            PdfPCell etiqueta = new PdfPCell(new Phrase(pares[i], ETIQUETA));
            etiqueta.setBackgroundColor(LILA);
            etiqueta.setBorderColor(LILA);
            etiqueta.setPadding(5);
            PdfPCell valor = new PdfPCell(new Phrase(texto(pares[i + 1]), TEXTO));
            valor.setBorderColor(LILA);
            valor.setPadding(5);
            valor.setHorizontalAlignment(Element.ALIGN_LEFT);
            tabla.addCell(etiqueta);
            tabla.addCell(valor);
        }
        return tabla;
    }

    private static String texto(String valor) {
        return valor == null || valor.isBlank() ? "—" : valor;
    }
}

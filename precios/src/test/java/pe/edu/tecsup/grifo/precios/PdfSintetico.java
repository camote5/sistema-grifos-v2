package pe.edu.tecsup.grifo.precios;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

/**
 * Variantes sintéticas del diseño de la adenda 1 de COMB-84 («USO INTERNO»): una tabla con encabezados de varias
 * líneas, la fila PLANTAS y filas de plantas con valores en una posición x.
 */
public final class PdfSintetico {

    public record Columna(double x, String nombre) {
    }

    public record Valor(String planta, double x, String texto) {
    }

    private final List<Columna> columnas = new ArrayList<>();
    private final List<Valor> valores = new ArrayList<>();
    private String planta = "CALLAO";

    public static PdfSintetico nuevo() {
        return new PdfSintetico();
    }

    public PdfSintetico columna(double x, String nombre) {
        columnas.add(new Columna(x, nombre));
        return this;
    }

    public PdfSintetico valor(String planta, double x, String texto) {
        valores.add(new Valor(planta, x, texto));
        return this;
    }

    public byte[] pdf() {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream salida = new ByteArrayOutputStream()) {
            PDPage pagina = new PDPage(new PDRectangle(792, 612));
            doc.addPage(pagina);
            try (PDPageContentStream c = new PDPageContentStream(doc, pagina)) {
                c.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 8);
                texto(c, 200, 60, "LISTA DE PRECIOS DE COMBUSTIBLES CON IMPUESTOS");
                texto(c, 350, 80, "ADDENDUM N° 1");
                texto(c, 520, 100, "LISTA COMB-99-2026");
                texto(c, 490, 112, "VIGENCIA A PARTIR DEL 25.11.2026");
                texto(c, 192, 130, "PRECIOS CON IMPUESTOS NO INCLUYEN DESCUENTOS Y FISE");
                int lineas = columnas.stream().mapToInt(k -> k.nombre().split(" ").length).max().orElse(1);
                double y0 = 160;
                for (Columna k : columnas) {
                    String[] palabras = k.nombre().split(" ");
                    for (int i = 0; i < palabras.length; i++) {
                        texto(c, k.x(), y0 + 12 * i, palabras[i]);
                    }
                }
                texto(c, 100, y0 + 12 * (lineas - 1), "PLANTAS");
                double y = y0 + 12 * lineas + 14;
                String actual = null;
                for (Valor v : valores) {
                    if (!v.planta().equals(actual)) {
                        y += 12;
                        actual = v.planta();
                        texto(c, 100, y, v.planta());
                    }
                    texto(c, v.x(), y, v.texto());
                }
                texto(c, 100, y + 30, "IMPUESTOS APLICADOS A ESTAS PLANTAS");
            }
            doc.save(salida);
            return salida.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void texto(PDPageContentStream c, double x, double yDesdeArriba, String texto) throws IOException {
        c.beginText();
        c.newLineAtOffset((float) x, (float) (612 - yDesdeArriba));
        c.showText(texto);
        c.endText();
    }
}

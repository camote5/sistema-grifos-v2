package pe.edu.tecsup.grifo.precios.lista;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Lee el PDF de la lista de precios de Petroperú por posición (x, y) de cada palabra, porque el texto plano
 * desalinea las columnas. Una tabla empieza en la fila "PLANTAS"; sus encabezados son las palabras de esa zona
 * agrupadas por rango x; cada valor va a la columna con la que más se superpone.
 */
@Component
public class LectorListaPetroperu {

    private static final Logger log = LoggerFactory.getLogger(LectorListaPetroperu.class);
    /** Un valor debe quedar al menos en esta fracción de su ancho dentro de la columna que se le asigna. */
    private static final double SUPERPOSICION_MINIMA = 0.5;
    /** Tamaños de la base (planta varchar(200), columna varchar(300)). */
    private static final int MAX_PLANTA = 200;
    private static final int MAX_COLUMNA = 300;

    /** La tabla no tiene la estructura esperada: se descarta entera (falla cerrado). */
    private static final class TablaIlegible extends RuntimeException {
        TablaIlegible(String motivo) {
            super(motivo, null, false, false);
        }
    }

    private static final Pattern NUMERO = Pattern.compile("COMB-\\d+-\\d{4}");
    private static final Pattern VIGENCIA =
            Pattern.compile("VIGENCIA\\s+A\\s+PARTIR\\s+DEL\\s+(\\d{2})\\.(\\d{2})\\.(\\d{4})");
    private static final Pattern VALOR = Pattern.compile("\\d+\\.\\d{4}");
    /** Filas que no son encabezado de columna: títulos, vigencia, impuestos. */
    private static final Pattern NO_ENCABEZADO = Pattern.compile(
            "PRECIOS CON|VIGENCIA|LISTA|ADDENDUM|USO INTERNO|LEY DE|IMPUESTOS|COMBUSTIBLES|GERENCIA|RODAJE|\\bIGV\\b");
    private static final double TOLERANCIA_FILA = 2.5;
    private static final double SEPARACION_COLUMNA = 6;

    public ListaLeida leer(byte[] pdf) {
        try (PDDocument documento = Loader.loadPDF(pdf)) {
            Extractor extractor = new Extractor();
            extractor.setSortByPosition(true);
            int paginas = documento.getNumberOfPages();
            if (paginas == 0) {
                throw new ListaIlegibleException("El PDF no tiene páginas");
            }
            List<ValorLista> valores = new ArrayList<>();
            String numero = null;
            LocalDate vigencia = null;
            for (int p = 1; p <= paginas; p++) {
                extractor.setStartPage(p);
                extractor.setEndPage(p);
                extractor.palabras.clear();
                String texto = extractor.getText(documento).toUpperCase();
                if (p == 1) {
                    Matcher n = NUMERO.matcher(texto);
                    numero = n.find() ? n.group() : null;
                    Matcher v = VIGENCIA.matcher(texto);
                    vigencia = v.find() ? LocalDate.of(Integer.parseInt(v.group(3)),
                            Integer.parseInt(v.group(2)), Integer.parseInt(v.group(1))) : null;
                }
                valores.addAll(leerPagina(texto, p, extractor.palabras));
            }
            if (numero == null) {
                throw new ListaIlegibleException("No se encontró el número de lista");
            }
            if (vigencia == null) {
                throw new ListaIlegibleException("No se encontró la vigencia de la lista");
            }
            if (valores.isEmpty()) {
                throw new ListaIlegibleException("No se encontró ninguna tabla de precios");
            }
            valores = sinAmbiguos(valores);
            if (valores.isEmpty()) {
                throw new ListaIlegibleException("Ninguna tabla de precios tiene una estructura confiable");
            }
            return new ListaLeida(numero, vigencia, List.copyOf(valores));
        } catch (IOException | RuntimeException e) {
            if (e instanceof ListaIlegibleException ilegible) {
                throw ilegible;
            }
            throw new ListaIlegibleException("No se pudo leer el PDF: " + e.getMessage(), e);
        }
    }

    // ---------- lectura de una página ----------

    private record Palabra(String texto, double xMin, double xMax, double y) {
        boolean esValor() {
            return VALOR.matcher(texto).matches();
        }
    }

    private static final class Fila {
        final List<Palabra> palabras = new ArrayList<>();
        double y;

        String texto() {
            StringBuilder sb = new StringBuilder();
            for (Palabra p : palabras) {
                sb.append(p.texto()).append(' ');
            }
            return sb.toString().trim();
        }

        double xInicial() {
            return palabras.get(0).xMin();
        }
    }

    private List<ValorLista> leerPagina(String textoPagina, int numeroPagina, List<Palabra> palabras) {
        List<Fila> filas = agruparEnFilas(palabras);
        Tabla tablaBase = textoPagina.contains("ADDENDUM N° 1") || textoPagina.contains("ADDENDUM N 1")
                ? Tabla.ADENDA_1
                : textoPagina.contains("ADDENDUM N° 2") || textoPagina.contains("ADDENDUM N 2") ? Tabla.ADENDA_2 : null;
        double yAmazonia = filas.stream().filter(f -> f.texto().contains("LEY DE PROMOCION"))
                .mapToDouble(f -> f.y).findFirst().orElse(Double.MAX_VALUE);
        List<ValorLista> resultado = new ArrayList<>();
        for (int i = 0; i < filas.size(); i++) {
            Fila fila = filas.get(i);
            if (!fila.palabras.get(0).texto().equals("PLANTAS")) {
                continue;
            }
            Tabla tabla = tablaBase != null ? tablaBase : fila.y > yAmazonia ? Tabla.AMAZONIA : Tabla.PAGINA_1;
            try {
                resultado.addAll(leerTabla(filas, i, tabla));
            } catch (TablaIlegible e) {
                log.warn("Página {}: se descarta la tabla {} de la lista: {}", numeroPagina, tabla, e.getMessage());
            }
        }
        return resultado;
    }

    private List<ValorLista> leerTabla(List<Fila> filas, int indicePlantas, Tabla tabla) {
        Fila filaPlantas = filas.get(indicePlantas);
        Palabra plantas = filaPlantas.palabras.get(0);
        double xPlantas = plantas.xMin();

        // fin del encabezado: la primera fila bajo PLANTAS que empieza en la columna de las plantas
        int primeraDeDatos = filas.size();
        for (int i = indicePlantas + 1; i < filas.size(); i++) {
            if (filas.get(i).xInicial() <= xPlantas + 3) {
                primeraDeDatos = i;
                break;
            }
        }
        // inicio del encabezado: hacia arriba hasta un título, la vigencia o los impuestos
        int inicio = indicePlantas;
        while (inicio > 0 && !NO_ENCABEZADO.matcher(filas.get(inicio - 1).texto()).find()) {
            inicio--;
        }
        List<Palabra> encabezado = new ArrayList<>();
        for (int i = inicio; i < primeraDeDatos; i++) {
            for (Palabra p : filas.get(i).palabras) {
                if (p.xMin() > plantas.xMax() && !p.texto().equals("PLANTAS")) {
                    encabezado.add(p);
                }
            }
        }
        List<Columna> columnas = agruparColumnas(encabezado);
        if (columnas.isEmpty()) {
            return List.of();
        }
        for (Columna c : columnas) {
            String nombre = c.nombre();
            Set<String> vistas = new HashSet<>();
            for (String palabra : nombre.split(" ")) {
                // un encabezado con una palabra repetida es el de dos columnas fundidas
                if (palabra.length() > 2 && !vistas.add(palabra)) {
                    throw new TablaIlegible("encabezado sospechoso (columnas fundidas): " + nombre);
                }
            }
            if (nombre.length() > MAX_COLUMNA) {
                throw new TablaIlegible("encabezado demasiado largo");
            }
        }
        List<ValorLista> valores = new ArrayList<>();
        for (int i = primeraDeDatos; i < filas.size(); i++) {
            Fila fila = filas.get(i);
            String texto = fila.texto();
            if (texto.startsWith("IMPUESTOS") || texto.startsWith("LEY DE") || texto.startsWith("GERENCIA")
                    || texto.startsWith("(*)") || texto.startsWith("RODAJE") || fila.xInicial() > xPlantas + 3) {
                break;
            }
            StringBuilder planta = new StringBuilder();
            boolean yaHayValor = false;
            List<Columna> usadas = new ArrayList<>();
            List<Object[]> fila_ = new ArrayList<>();
            for (Palabra p : fila.palabras) {
                if (p.esValor()) {
                    yaHayValor = true;
                    Columna c = columnaDe(columnas, p);
                    if (usadas.contains(c)) {
                        throw new TablaIlegible("dos valores en la misma columna (" + c.nombre() + ") de la fila "
                                + planta.toString().trim());
                    }
                    usadas.add(c);
                    fila_.add(new Object[] {c, new BigDecimal(p.texto())});
                } else if (!yaHayValor) {
                    planta.append(p.texto()).append(' ');
                }
            }
            String nombrePlanta = planta.toString().trim();
            if (nombrePlanta.length() > MAX_PLANTA) {
                throw new TablaIlegible("nombre de planta demasiado largo");
            }
            for (Object[] celda : fila_) {
                BigDecimal valor = (BigDecimal) celda[1];
                // un 0.0000 es "sin precio", no un precio: nunca debe llegar a un cálculo
                if (valor.signum() > 0) {
                    valores.add(new ValorLista(tabla, nombrePlanta, ((Columna) celda[0]).nombre(), valor));
                }
            }
        }
        return valores;
    }

    // ---------- columnas ----------

    private static final class Columna {
        double xMin = Double.MAX_VALUE;
        double xMax = -Double.MAX_VALUE;
        final List<Palabra> palabras = new ArrayList<>();

        void agregar(Palabra p) {
            palabras.add(p);
            xMin = Math.min(xMin, p.xMin());
            xMax = Math.max(xMax, p.xMax());
        }

        /** Palabras de arriba abajo; las letras sueltas de una misma fila ("G L P") se pegan: GLP. */
        String nombre() {
            List<Palabra> orden = new ArrayList<>(palabras);
            orden.sort(Comparator.comparingDouble(Palabra::y));
            List<List<Palabra>> filas = new ArrayList<>();
            double ultimaY = 0;
            for (Palabra p : orden) {
                if (filas.isEmpty() || p.y() - ultimaY > TOLERANCIA_FILA) {
                    filas.add(new ArrayList<>());
                }
                filas.get(filas.size() - 1).add(p);
                ultimaY = p.y();
            }
            List<String> partes = new ArrayList<>();
            for (List<Palabra> fila : filas) {
                fila.sort(Comparator.comparingDouble(Palabra::xMin));
                Palabra anterior = null;
                for (Palabra p : fila) {
                    boolean pegar = anterior != null && anterior.texto().length() == 1 && p.texto().length() == 1
                            && Character.isLetter(anterior.texto().charAt(0)) && Character.isLetter(p.texto().charAt(0));
                    if (pegar) {
                        partes.set(partes.size() - 1, partes.get(partes.size() - 1) + p.texto());
                    } else {
                        partes.add(p.texto());
                    }
                    anterior = p;
                }
            }
            return String.join(" ", partes);
        }
    }

    private static List<Columna> agruparColumnas(List<Palabra> encabezado) {
        List<Palabra> porX = new ArrayList<>(encabezado);
        porX.sort(Comparator.comparingDouble(Palabra::xMin));
        List<Columna> columnas = new ArrayList<>();
        Columna actual = null;
        for (Palabra p : porX) {
            if (actual == null || p.xMin() - actual.xMax >= SEPARACION_COLUMNA) {
                actual = new Columna();
                columnas.add(actual);
            }
            actual.agregar(p);
        }
        return columnas;
    }

    /**
     * La columna con la que el valor se superpone al menos la mitad de su ancho y con ninguna otra. Si no hay una
     * así, el valor no se asigna a la «más cercana»: la tabla se descarta.
     */
    private static Columna columnaDe(List<Columna> columnas, Palabra valor) {
        double ancho = Math.max(valor.xMax() - valor.xMin(), 1);
        Columna mejor = null;
        double mejorSuperposicion = 0;
        int conSuperposicion = 0;
        for (Columna c : columnas) {
            double s = Math.min(c.xMax, valor.xMax()) - Math.max(c.xMin, valor.xMin());
            if (s > 0) {
                conSuperposicion++;
                if (s > mejorSuperposicion) {
                    mejorSuperposicion = s;
                    mejor = c;
                }
            }
        }
        if (mejor == null) {
            throw new TablaIlegible("el valor " + valor.texto() + " no queda bajo ningún encabezado");
        }
        if (conSuperposicion > 1) {
            throw new TablaIlegible("el valor " + valor.texto() + " queda bajo más de un encabezado");
        }
        if (mejorSuperposicion < ancho * SUPERPOSICION_MINIMA) {
            throw new TablaIlegible("el valor " + valor.texto() + " está desalineado con su encabezado");
        }
        return mejor;
    }

    /** Quita los valores de una (tabla, planta, columna) que aparece con valores distintos: no se sabe cuál vale. */
    private static List<ValorLista> sinAmbiguos(List<ValorLista> valores) {
        Map<String, List<ValorLista>> porClave = new LinkedHashMap<>();
        for (ValorLista v : valores) {
            String clave = v.tabla() + "|" + BuscadorDeColumna.normalizar(v.planta()) + "|"
                    + BuscadorDeColumna.normalizar(v.columna());
            porClave.computeIfAbsent(clave, k -> new ArrayList<>()).add(v);
        }
        List<ValorLista> resultado = new ArrayList<>();
        for (List<ValorLista> grupo : porClave.values()) {
            boolean iguales = grupo.stream().map(v -> v.valor().stripTrailingZeros()).distinct().count() == 1;
            if (iguales) {
                resultado.add(grupo.get(0));
            } else {
                log.warn("Valores distintos para {} / {} / {}: se descartan", grupo.get(0).tabla(),
                        grupo.get(0).planta(), grupo.get(0).columna());
            }
        }
        return resultado;
    }

    // ---------- filas ----------

    private static List<Fila> agruparEnFilas(List<Palabra> palabras) {
        List<Palabra> porY = new ArrayList<>(palabras);
        porY.sort(Comparator.comparingDouble(Palabra::y).thenComparingDouble(Palabra::xMin));
        List<Fila> filas = new ArrayList<>();
        Fila actual = null;
        double ultimaY = 0;
        for (Palabra p : porY) {
            if (actual == null || p.y() - ultimaY > TOLERANCIA_FILA) {
                actual = new Fila();
                actual.y = p.y();
                filas.add(actual);
            }
            actual.palabras.add(p);
            ultimaY = p.y();
        }
        for (Fila f : filas) {
            f.palabras.sort(Comparator.comparingDouble(Palabra::xMin));
        }
        return filas;
    }

    /**
     * Recoge cada palabra con su posición. PDFBox entrega tramos con varias palabras, así que se parten por los
     * espacios y por los huecos entre letras (los encabezados vienen con letras separadas, como "G L P").
     */
    private static final class Extractor extends PDFTextStripper {
        private static final double HUECO = 1.0;
        final List<Palabra> palabras = new ArrayList<>();

        Extractor() throws IOException {
            super();
        }

        @Override
        protected void writeString(String texto, List<TextPosition> posiciones) throws IOException {
            StringBuilder actual = new StringBuilder();
            double xMin = 0;
            double xMax = 0;
            double y = 0;
            for (TextPosition t : posiciones) {
                String u = t.getUnicode();
                boolean espacio = u.isBlank();
                boolean hueco = actual.length() > 0 && t.getXDirAdj() - xMax > HUECO;
                if ((espacio || hueco) && actual.length() > 0) {
                    palabras.add(new Palabra(actual.toString().toUpperCase(), xMin, xMax, y));
                    actual.setLength(0);
                }
                if (espacio) {
                    continue;
                }
                if (actual.length() == 0) {
                    xMin = t.getXDirAdj();
                    y = t.getYDirAdj();
                }
                actual.append(u);
                xMax = t.getXDirAdj() + t.getWidthDirAdj();
            }
            if (actual.length() > 0) {
                palabras.add(new Palabra(actual.toString().toUpperCase(), xMin, xMax, y));
            }
            super.writeString(texto, posiciones);
        }
    }
}

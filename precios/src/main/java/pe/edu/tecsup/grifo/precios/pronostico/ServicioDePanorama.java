package pe.edu.tecsup.grifo.precios.pronostico;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import pe.edu.tecsup.grifo.precios.comun.Fechas;
import pe.edu.tecsup.grifo.precios.pronostico.ArbolDeConocimiento.Evaluacion;
import pe.edu.tecsup.grifo.precios.pronostico.ArbolDeConocimiento.Resultado;
import pe.edu.tecsup.grifo.precios.pronostico.ArbolDeConocimiento.Umbrales;
import pe.edu.tecsup.grifo.precios.pronostico.Repaso.ListaLeida;
import pe.edu.tecsup.grifo.precios.web.IntervencionDto;

/**
 * El «panorama de precios»: señales, pronóstico de la próxima lista de Petroperú y alertas. Todo con reglas fijas y
 * cifras calculadas aquí; no cambia ningún precio. Los umbrales viven en la tabla {@code ajuste}.
 */
@Service
public class ServicioDePanorama {

    static final String ALTA = "ALTA";
    static final String MEDIA = "MEDIA";
    private static final int MINIMO_REPASADAS = 5;
    private static final int MINIMO_CASOS_RANGO = 3;
    private static final Duration PETROPERU_SIN_REVISAR = Duration.ofHours(24);
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("dd/MM HH:mm");
    private static final Map<String, String> NOMBRE_SENAL = Map.of("BRENT", "del Brent", "WTI", "del WTI",
            "TC_VENTA", "del dólar");

    private final JdbcTemplate jdbc;
    private final Variaciones variaciones;
    private final Repaso repaso;

    public ServicioDePanorama(JdbcTemplate jdbc, Variaciones variaciones, Repaso repaso) {
        this.jdbc = jdbc;
        this.variaciones = variaciones;
        this.repaso = repaso;
    }

    public Panorama panorama(IntervencionDto intervencion) {
        return panorama(intervencion, Fechas.ahora());
    }

    public Panorama panorama(IntervencionDto intervencion, OffsetDateTime ahora) {
        Map<String, BigDecimal> ajustes = ajustes();
        Umbrales umbrales = new Umbrales(ajustes.get("arbol.brent_3d_pct"), ajustes.get("arbol.tc_7d_pct"),
                ajustes.get("arbol.margen_dias"), ajustes.get("arbol.cambio_minimo_pct"));
        List<Panorama.Senal> senales = variaciones.senales(ahora);
        List<ListaLeida> listas = listasRigiendo(ahora);
        Panorama.Pronostico pronostico = pronostico(senales, listas, ahora, umbrales,
                ajustes.get("arbol.repaso_max").intValue());
        List<Panorama.Alerta> alertas = alertas(intervencion, senales, umbrales, ajustes.get("arbol.salto_pct"), ahora);
        return new Panorama(Fechas.enLima(ahora), senales, pronostico, alertas);
    }

    private Map<String, BigDecimal> ajustes() {
        Map<String, BigDecimal> ajustes = new HashMap<>();
        jdbc.query("SELECT clave, valor FROM ajuste WHERE clave LIKE 'arbol.%'",
                rs -> {
                    ajustes.put(rs.getString("clave"), rs.getBigDecimal("valor"));
                });
        return ajustes;
    }

    /** Las listas leídas cuya vigencia ya llegó, de la más antigua a la más nueva. */
    private List<ListaLeida> listasRigiendo(OffsetDateTime ahora) {
        return jdbc.query("SELECT id, vigente_desde FROM lista_petroperu WHERE estado = 'LEIDA' AND vigente_desde <= ?"
                + " ORDER BY vigente_desde, id", (rs, n) -> new ListaLeida(rs.getLong("id"),
                        rs.getObject("vigente_desde", OffsetDateTime.class)), ahora);
    }

    private Panorama.Pronostico pronostico(List<Panorama.Senal> senales, List<ListaLeida> listas,
            OffsetDateTime ahora, Umbrales umbrales, int maximo) {
        ListaLeida ultima = listas.isEmpty() ? null : listas.get(listas.size() - 1);
        Evaluacion hoy = ArbolDeConocimiento.evaluar(repaso.entradaA(ahora, ultima, Repaso.intervaloMedio(listas)),
                umbrales);
        Repaso.Referencia referencia = referencia();
        Repaso.Resultados pasadas = repaso.repasar(listas, maximo, umbrales, referencia);
        BigDecimal aciertoPct = pasadas.repasadas() < MINIMO_REPASADAS ? null
                : BigDecimal.valueOf(pasadas.aciertos() * 100L)
                        .divide(BigDecimal.valueOf(pasadas.repasadas()), 0, RoundingMode.HALF_UP);
        List<BigDecimal> cambios = pasadas.casos().stream().filter(c -> c.predicho() == hoy.resultado())
                .map(Repaso.Caso::cambioDelProducto).filter(c -> c != null).toList();
        boolean hayRango = hoy.resultado().sentido() != null && referencia != null
                && cambios.size() >= MINIMO_CASOS_RANGO;
        return new Panorama.Pronostico(hoy.resultado().name(), hoy.resultado().titulo(), hoy.condiciones(),
                pasadas.aciertos(), pasadas.repasadas(), aciertoPct,
                hayRango ? cambios.stream().min(Comparator.naturalOrder()).orElseThrow() : null,
                hayRango ? cambios.stream().max(Comparator.naturalOrder()).orElseThrow() : null,
                hayRango ? referencia.nombre() : null);
    }

    /**
     * El producto del rango: Gasohol Regular (clave {@code GASOHOL_REGULAR} del catálogo), en la planta de la primera
     * sede. Si no existe, no es automático o no tiene columna de lista, no hay rango.
     */
    private Repaso.Referencia referencia() {
        return jdbc.query("SELECT p.nombre, f.tabla, f.columna, (SELECT s.planta FROM sede s WHERE s.activa"
                + " ORDER BY s.codigo LIMIT 1) AS planta FROM fuente_producto f JOIN producto p ON p.id = f.producto_id"
                + " WHERE p.codigo = 'GASOHOL_REGULAR' AND p.modo = 'AUTOMATICO'",
                (rs, n) -> rs.getString("planta") == null ? null : new Repaso.Referencia(rs.getString("nombre"),
                        rs.getString("tabla"), rs.getString("planta"), rs.getString("columna")))
                .stream().findFirst().orElse(null);
    }

    // ---- Alertas -------------------------------------------------------------------------------------------------

    private List<Panorama.Alerta> alertas(IntervencionDto intervencion, List<Panorama.Senal> senales,
            Umbrales umbrales, BigDecimal saltoPct, OffsetDateTime ahora) {
        List<Panorama.Alerta> alertas = new ArrayList<>();
        for (IntervencionDto.Requiere r : intervencion.requieren()) {
            alertas.add(deIntervencion(r));
        }
        for (IntervencionDto.EmergenciaVigente e : intervencion.emergencias()) {
            alertas.add(new Panorama.Alerta("EMERGENCIA_VIGENTE", MEDIA,
                    "Precio de emergencia en vigor: " + e.nombreProducto() + " en " + e.sede(),
                    "Fijado en S/ " + dinero(e.precio()) + (e.precioAnterior() == null ? ""
                            : " (antes S/ " + dinero(e.precioAnterior()) + ")") + ": " + e.motivo(),
                    e.sede(), e.producto(), e.desde()));
        }
        for (Panorama.Senal s : senales) {
            alertasDeSenal(s, umbrales, ahora, alertas);
        }
        alertaDePetroperu(ahora).ifPresent(alertas::add);
        alertas.addAll(saltos(saltoPct, ahora));
        alertas.sort(Comparator.comparing((Panorama.Alerta a) -> ALTA.equals(a.gravedad()) ? 0 : 1)
                .thenComparing(Panorama.Alerta::desde, Comparator.nullsLast(Comparator.reverseOrder())));
        return alertas;
    }

    private static Panorama.Alerta deIntervencion(IntervencionDto.Requiere r) {
        if ("LISTA_ILEGIBLE".equals(r.tipo())) {
            return new Panorama.Alerta("LISTA_ILEGIBLE", ALTA, "Lista de Petroperú sin poder leerse", r.motivo(), null,
                    null, r.desde());
        }
        String detalle = (r.motivo() == null ? "Sin motivo registrado" : quitarPunto(r.motivo())) + "."
                + (r.precioPublicado() == null ? "" : " Se sigue cobrando S/ " + dinero(r.precioPublicado()) + ".");
        return new Panorama.Alerta(r.tipo(), ALTA, "Precio retenido: " + r.nombreProducto() + " en " + r.sede(),
                detalle, r.sede(), r.producto(), r.desde());
    }

    private void alertasDeSenal(Panorama.Senal s, Umbrales umbrales, OffsetDateTime ahora,
            List<Panorama.Alerta> alertas) {
        String de = NOMBRE_SENAL.get(s.tipo());
        if (s.valor() == null) {
            // el WTI es opcional: sin lecturas nunca no es una falla
            if (!"WTI".equals(s.tipo())) {
                alertas.add(new Panorama.Alerta("FUENTE_VENCIDA", ALTA, "Sin datos recientes " + de,
                        "Aún no hay datos " + de + ": no se puede evaluar el pronóstico.", null, null,
                        Fechas.enLima(ahora)));
            }
            return;
        }
        if (!s.vigente()) {
            // el pronóstico no usa el WTI: su fuente vencida avisa, pero con menos gravedad
            alertas.add(new Panorama.Alerta("FUENTE_VENCIDA", "WTI".equals(s.tipo()) ? MEDIA : ALTA, "Sin datos recientes " + de,
                    "El último dato " + de + " es del " + HORA.format(s.fechaDato()) + ": el pronóstico no lo usa.",
                    null, null, s.fechaDato()));
            return;
        }
        BigDecimal umbral = "BRENT".equals(s.tipo()) ? umbrales.brent3dPct()
                : "TC_VENTA".equals(s.tipo()) ? umbrales.tc7dPct() : null;
        if (umbral == null || s.variacionPct() == null || s.variacionPct().abs().compareTo(umbral) <= 0) {
            return;
        }
        String verbo = s.variacionPct().signum() > 0 ? "subió" : "bajó";
        String cifra = s.variacionPct().abs().toPlainString() + " % en " + s.dias() + " días";
        String detalle = "BRENT".equals(s.tipo())
                ? "El Brent " + verbo + " " + cifra + " (US$ " + s.valor().toPlainString()
                        + "). Suele adelantar un cambio de la lista de Petroperú."
                : "El dólar " + verbo + " " + cifra + " (S/ " + s.valor().toPlainString()
                        + "). Puede mover los costos de la próxima lista.";
        alertas.add(new Panorama.Alerta("SENAL_BRUSCA", MEDIA, ("BRENT".equals(s.tipo()) ? "El Brent" : "El dólar")
                + " se movió bruscamente", detalle, null, null, s.fechaDato()));
    }

    /** Sin ninguna revisión anotada (la migración V7 siembra la fila al migrar) o con más de 24 h, hay alerta. */
    private java.util.Optional<Panorama.Alerta> alertaDePetroperu(OffsetDateTime ahora) {
        List<OffsetDateTime> anotadas = jdbc.query("SELECT revisada_en FROM revision_fuente WHERE fuente = 'PETROPERU'",
                (rs, n) -> Fechas.enLima(rs.getObject("revisada_en", OffsetDateTime.class)));
        if (anotadas.isEmpty()) {
            return java.util.Optional.of(new Panorama.Alerta("FUENTE_VENCIDA", ALTA, "Petroperú sin revisar",
                    "Aún no se ha revisado la lista de Petroperú.", null, null, Fechas.enLima(ahora)));
        }
        return anotadas.stream().findFirst()
                .filter(revisada -> Duration.between(revisada, ahora).compareTo(PETROPERU_SIN_REVISAR) > 0)
                .map(revisada -> new Panorama.Alerta("FUENTE_VENCIDA", ALTA, "Petroperú sin revisar",
                        "La lista de Petroperú no se revisa desde el " + HORA.format(revisada) + ".", null, null,
                        revisada));
    }

    /** Precios publicados en los últimos 7 días que cambiaron más de {@code saltoPct} % frente al anterior. */
    private List<Panorama.Alerta> saltos(BigDecimal saltoPct, OffsetDateTime ahora) {
        record Salto(String sede, String producto, String nombre, BigDecimal anterior, BigDecimal precio,
                OffsetDateTime desde) {
        }
        // lo publicado en los últimos 8 días más la fila anterior de cada sede y producto (contra la que se mide)
        List<Salto> filas = jdbc.query("""
                WITH recientes AS (
                    SELECT pp.* FROM precio_publicado pp
                    WHERE pp.vigente_desde <= ? AND (pp.vigente_desde >= ? OR pp.id IN (
                        SELECT DISTINCT ON (x.sede_id, x.producto_id) x.id FROM precio_publicado x
                        WHERE x.vigente_desde < ? ORDER BY x.sede_id, x.producto_id, x.version DESC))
                )
                SELECT * FROM (
                    SELECT s.codigo AS sede, p.codigo AS producto, p.nombre, pp.precio, pp.vigente_desde,
                           lag(pp.precio) OVER (PARTITION BY pp.sede_id, pp.producto_id ORDER BY pp.version) AS anterior
                    FROM recientes pp JOIN sede s ON s.id = pp.sede_id JOIN producto p ON p.id = pp.producto_id) t
                WHERE vigente_desde >= ? AND anterior > 0 ORDER BY vigente_desde DESC""",
                (rs, n) -> new Salto(rs.getString("sede"), rs.getString("producto"), rs.getString("nombre"),
                        rs.getBigDecimal("anterior"), rs.getBigDecimal("precio"),
                        Fechas.enLima(rs.getObject("vigente_desde", OffsetDateTime.class))),
                ahora, ahora.minusDays(8), ahora.minusDays(8), ahora.minusDays(7));
        return filas.stream().flatMap(f -> {
            BigDecimal pct = f.precio().subtract(f.anterior()).divide(f.anterior(), 10, RoundingMode.HALF_UP)
                    .multiply(BigDecimal.valueOf(100)).setScale(1, RoundingMode.HALF_UP);
            if (pct.abs().compareTo(saltoPct) <= 0) {
                return Stream.<Panorama.Alerta>empty();
            }
            return Stream.of(new Panorama.Alerta("SALTO_DE_PRECIO", MEDIA,
                    "Salto de precio: " + f.nombre() + " en " + f.sede(),
                    (pct.signum() > 0 ? "Subió " : "Bajó ") + pct.abs().toPlainString() + " % (de S/ "
                            + dinero(f.anterior()) + " a S/ " + dinero(f.precio()) + ").",
                    f.sede(), f.producto(), f.desde()));
        }).toList();
    }

    private static String dinero(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static String quitarPunto(String texto) {
        return texto.endsWith(".") ? texto.substring(0, texto.length() - 1) : texto;
    }
}

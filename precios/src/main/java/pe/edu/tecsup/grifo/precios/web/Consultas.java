package pe.edu.tecsup.grifo.precios.web;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import pe.edu.tecsup.grifo.precios.comun.DatoInvalidoException;
import pe.edu.tecsup.grifo.precios.comun.Fechas;
import pe.edu.tecsup.grifo.precios.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.precios.precio.PrecioPublicado;

/** Lecturas de ms-precios para la API REST (consultas directas: son listados, no reglas). */
@Component
class Consultas {

    static final Set<String> RESULTADOS = Set.of("PENDIENTE", "RETENIDO", "FORZADO", "PUBLICADO");
    private static final List<String> SENALES = List.of("TC_COMPRA", "TC_VENTA", "BRENT", "WTI");

    private final JdbcTemplate jdbc;
    private final TransactionTemplate foto;

    /** Solo para pruebas: corre justo después de leer las filas de {@code vigentes} y antes de leer la versión. */
    Runnable alTerminarLasFilas = () -> { };

    Consultas(JdbcTemplate jdbc, PlatformTransactionManager tx) {
        this.jdbc = jdbc;
        // REPEATABLE READ de solo lectura: todas las consultas de vigentes ven la misma foto de la base
        this.foto = new TransactionTemplate(tx);
        this.foto.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        this.foto.setReadOnly(true);
    }

    /**
     * Los precios ya vigentes con versión mayor que {@code desdeVersion}, en orden de versión. Sin versión (o 0), o al
     * pedir una sede, solo el precio actual de cada sede y combustible.
     */
    PreciosVigentes vigentes(Long desdeVersion, String sede) {
        return foto.execute(estado -> vigentesEnLaFoto(desdeVersion, sede));
    }

    private PreciosVigentes vigentesEnLaFoto(Long desdeVersion, String sede) {
        OffsetDateTime ahora = Fechas.ahora();
        if (sede != null && jdbc.queryForObject("SELECT count(*) FROM sede WHERE codigo = ?", Integer.class, sede) == 0) {
            throw new RecursoNoEncontradoException("No existe la sede " + sede);
        }
        long desde = desdeVersion == null ? 0 : desdeVersion;
        boolean soloActuales = desde <= 0 || sede != null;
        StringBuilder sql = new StringBuilder("SELECT s.codigo AS sede, p.codigo AS producto, pp.precio, pp.version,"
                + " pp.vigente_desde, pp.origen FROM precio_publicado pp JOIN sede s ON s.id = pp.sede_id"
                + " JOIN producto p ON p.id = pp.producto_id WHERE pp.vigente_desde <= ? AND pp.version > ?");
        List<Object> args = new ArrayList<>(List.of(ahora, desde));
        if (sede != null) {
            sql.append(" AND s.codigo = ?");
            args.add(sede);
        }
        if (soloActuales) {
            sql.append(" AND pp.version = (SELECT max(q.version) FROM precio_publicado q WHERE q.sede_id = pp.sede_id"
                    + " AND q.producto_id = pp.producto_id AND q.vigente_desde <= ?)");
            args.add(ahora);
        }
        sql.append(" ORDER BY pp.version");
        List<PrecioVigente> precios = jdbc.query(sql.toString(), (rs, n) -> new PrecioVigente(rs.getString("sede"),
                rs.getString("producto"), rs.getBigDecimal("precio"), rs.getLong("version"),
                Fechas.enLima(rs.getObject("vigente_desde", OffsetDateTime.class)), rs.getString("origen")),
                args.toArray());
        alTerminarLasFilas.run();
        long actual = jdbc.queryForObject("SELECT coalesce(max(version), 0) FROM precio_publicado"
                + " WHERE vigente_desde <= ?", Long.class, ahora);
        return new PreciosVigentes(actual, precios);
    }

    PrecioVigente aPrecio(PrecioPublicado p) {
        String sede = jdbc.queryForObject("SELECT codigo FROM sede WHERE id = ?", String.class, p.getSedeId());
        String producto = jdbc.queryForObject("SELECT codigo FROM producto WHERE id = ?", String.class,
                p.getProductoId());
        return new PrecioVigente(sede, producto, p.getPrecio(), p.getVersion(), Fechas.enLima(p.getVigenteDesde()),
                p.getOrigen());
    }

    List<CalculoDto> calculos(String sede, String resultado, Integer limite) {
        if (resultado != null && !RESULTADOS.contains(resultado)) {
            throw new DatoInvalidoException("El resultado debe ser uno de " + new java.util.TreeSet<>(RESULTADOS));
        }
        int tope = limite == null ? 200 : Math.max(1, Math.min(limite, 1000));
        StringBuilder sql = new StringBuilder(CALCULOS + " WHERE 1 = 1");
        List<Object> args = new ArrayList<>();
        if (sede != null) {
            sql.append(" AND s.codigo = ?");
            args.add(sede);
        }
        if (resultado != null) {
            sql.append(" AND c.resultado = ?");
            args.add(resultado);
        }
        sql.append(" ORDER BY c.id DESC LIMIT ?");
        args.add(tope);
        return jdbc.query(sql.toString(), (rs, n) -> aCalculo(rs), args.toArray());
    }

    Optional<CalculoDto> calculo(Long id) {
        return jdbc.query(CALCULOS + " WHERE c.id = ?", (rs, n) -> aCalculo(rs), id).stream().findFirst();
    }

    private static final String CALCULOS = "SELECT c.id, s.codigo AS sede, p.codigo AS producto, l.numero AS lista,"
            + " c.costo, c.precio, c.resultado, c.motivo, c.vigente_desde, c.creado_en FROM calculo c"
            + " JOIN sede s ON s.id = c.sede_id JOIN producto p ON p.id = c.producto_id"
            + " LEFT JOIN lista_petroperu l ON l.id = c.lista_id";

    private static CalculoDto aCalculo(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new CalculoDto(rs.getLong("id"), rs.getString("sede"), rs.getString("producto"), rs.getString("lista"),
                rs.getBigDecimal("costo"), rs.getBigDecimal("precio"), rs.getString("resultado"),
                rs.getString("motivo"), Fechas.enLima(rs.getObject("vigente_desde", OffsetDateTime.class)),
                Fechas.enLima(rs.getObject("creado_en", OffsetDateTime.class)));
    }

    List<ParametroDto> parametros() {
        return jdbc.query(PARAMETROS + " ORDER BY s.codigo, p.codigo", (rs, n) -> aParametro(rs, null));
    }

    ParametroDto parametro(String sede, String producto, CalculoDto calculo) {
        return jdbc.query(PARAMETROS + " WHERE s.codigo = ? AND p.codigo = ?", (rs, n) -> aParametro(rs, calculo),
                sede, producto).stream().findFirst().orElseThrow();
    }

    private static final String PARAMETROS = "SELECT s.codigo AS sede, p.codigo AS producto, pa.flete, pa.margen,"
            + " pa.margen_minimo, pa.redondeo, pa.max_cambio, pa.max_cambio_dia, pa.max_salto_lista,"
            + " pa.actualizado_por, pa.actualizado_en FROM parametro pa JOIN sede s ON s.id = pa.sede_id"
            + " JOIN producto p ON p.id = pa.producto_id";

    private static ParametroDto aParametro(java.sql.ResultSet rs, CalculoDto calculo) throws java.sql.SQLException {
        return new ParametroDto(rs.getString("sede"), rs.getString("producto"), rs.getBigDecimal("flete"),
                rs.getBigDecimal("margen"), rs.getBigDecimal("margen_minimo"), rs.getBigDecimal("redondeo"),
                rs.getBigDecimal("max_cambio"), rs.getBigDecimal("max_cambio_dia"), rs.getBigDecimal("max_salto_lista"),
                (Integer) rs.getObject("actualizado_por"),
                Fechas.enLima(rs.getObject("actualizado_en", OffsetDateTime.class)), calculo);
    }

    FuentesDto fuentes() {
        OffsetDateTime ahora = Fechas.ahora();
        FuentesDto.ListaDto lista = jdbc.query("SELECT l.numero, l.url, l.vigente_desde, l.estado, l.leida_en,"
                + " (SELECT count(*) FROM valor_lista v WHERE v.lista_id = l.id) AS valores FROM lista_petroperu l"
                + " ORDER BY l.leida_en DESC, l.id DESC LIMIT 1",
                (rs, n) -> new FuentesDto.ListaDto(rs.getString("numero"), rs.getString("url"),
                        Fechas.enLima(rs.getObject("vigente_desde", OffsetDateTime.class)), rs.getString("estado"),
                        Fechas.enLima(rs.getObject("leida_en", OffsetDateTime.class)), rs.getInt("valores")))
                .stream().findFirst().orElse(null);
        List<FuentesDto.SenalDto> senales = new ArrayList<>();
        for (String tipo : SENALES) {
            jdbc.query("SELECT tipo, valor, fuente, fecha_dato, leida_en FROM senal WHERE tipo = ?"
                    + " ORDER BY leida_en DESC, id DESC LIMIT 1", (rs, n) -> {
                        OffsetDateTime leida = rs.getObject("leida_en", OffsetDateTime.class);
                        return new FuentesDto.SenalDto(rs.getString("tipo"), rs.getBigDecimal("valor"),
                                rs.getString("fuente"), Fechas.enLima(rs.getObject("fecha_dato", OffsetDateTime.class)),
                                Fechas.enLima(leida), Duration.between(leida, ahora).toMinutes());
                    }, tipo).forEach(senales::add);
        }
        return new FuentesDto(lista, senales);
    }
}

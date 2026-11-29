package pe.edu.tecsup.grifo.playa;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.caja.CajaService;
import pe.edu.tecsup.grifo.caja.dto.CajaDtos.CajaResponse;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.inventario.StockService;
import pe.edu.tecsup.grifo.inventario.dto.StockResponse;
import pe.edu.tecsup.grifo.isla.Isla;
import pe.edu.tecsup.grifo.isla.IslaRepository;
import pe.edu.tecsup.grifo.isla.Manguera;
import pe.edu.tecsup.grifo.isla.Surtidor;
import pe.edu.tecsup.grifo.playa.PanelTerminal.Combustible;
import pe.edu.tecsup.grifo.playa.PanelTerminal.MangueraDeCombustible;
import pe.edu.tecsup.grifo.playa.PanelTerminal.MangueraDeSurtidor;
import pe.edu.tecsup.grifo.playa.PanelTerminal.Operador;
import pe.edu.tecsup.grifo.playa.PanelTerminal.Turno;
import pe.edu.tecsup.grifo.playa.PanelTerminal.UltimoDespacho;
import pe.edu.tecsup.grifo.producto.CatalogoDeCombustibles;
import pe.edu.tecsup.grifo.producto.PrecioProducto;
import pe.edu.tecsup.grifo.producto.PrecioProductoRepository;
import pe.edu.tecsup.grifo.producto.Producto;
import pe.edu.tecsup.grifo.terminal.SesionTerminal;
import pe.edu.tecsup.grifo.terminal.Terminal;
import pe.edu.tecsup.grifo.terminal.TerminalService;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.TerminalDeSesion;
import pe.edu.tecsup.grifo.turno.TurnoRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;

/**
 * Panel de la terminal de playa (prototipo "Terminal de ventas"). Una terminal de playa ve su isla;
 * una de oficina, todas las islas activas de su estación. Solo se ofrecen combustibles con precio
 * vigente y mangueras operativas: lo mismo que acepta POST /ventas.
 */
@Service
public class PanelTerminalService {

    static final String DISPONIBLE = "DISPONIBLE";
    static final String FUERA_DE_SERVICIO = "FUERA_DE_SERVICIO";

    private final TerminalService terminales;
    private final CajaService cajas;
    private final IslaRepository islas;
    private final PrecioProductoRepository precios;
    private final TurnoRepository turnos;
    private final JdbcTemplate jdbc;
    private final CatalogoDeCombustibles catalogo;
    private final StockService stock;

    public PanelTerminalService(TerminalService terminales, CajaService cajas, IslaRepository islas,
            PrecioProductoRepository precios, TurnoRepository turnos, JdbcTemplate jdbc,
            CatalogoDeCombustibles catalogo, StockService stock) {
        this.terminales = terminales;
        this.cajas = cajas;
        this.islas = islas;
        this.precios = precios;
        this.turnos = turnos;
        this.jdbc = jdbc;
        this.catalogo = catalogo;
        this.stock = stock;
    }

    @Transactional(readOnly = true)
    public PanelTerminal panel(Sesion sesion) {
        SesionTerminal enTerminal = terminales.sesionVigente(sesion);
        Terminal terminal = enTerminal.getTerminal();
        Usuario usuario = enTerminal.getUsuario();
        CajaResponse caja = cajas.abiertaDe(usuario.getId()).orElse(null);

        List<Isla> islasDelPanel = terminal.getIsla() != null ? List.of(terminal.getIsla())
                : islas.findAll().stream()
                        .filter(i -> i.getEstacion().getId().equals(terminal.getEstacion().getId()) && i.estaActiva())
                        .sorted(Comparator.comparing(Isla::getCodigo))
                        .toList();
        List<Manguera> todas = islasDelPanel.stream().flatMap(i -> i.getSurtidores().stream())
                .flatMap(s -> s.getMangueras().stream()).toList();
        Map<Integer, BigDecimal> precioPorProducto = precios.vigentesDeEstacion(
                        todas.stream().map(m -> m.getTanque().getProducto().getId()).collect(Collectors.toSet()),
                        terminal.getEstacion().getId())
                .stream().collect(Collectors.toMap(p -> p.getProducto().getId(), PrecioProducto::getPrecio));
        Map<Integer, UltimoDespacho> ultimos = ultimosDespachos(islasDelPanel.stream()
                .flatMap(i -> i.getSurtidores().stream()).map(Surtidor::getId).toList());

        // Solo para avisar en la terminal: la venta no mira el stock y se registra igual (docs/v2/backend.md, 4.26).
        Set<Integer> tanquesSinStock = stock.listar(true, terminal.getEstacion().getId()).stream()
                .filter(t -> t.stockGal().signum() <= 0).map(StockResponse::tanqueId).collect(Collectors.toSet());

        Map<String, String> nombresCortos = catalogo.nombresCortos();
        List<PanelTerminal.Surtidor> surtidores = new ArrayList<>();
        Map<Integer, Combustible> combustibles = new LinkedHashMap<>();
        for (Isla isla : islasDelPanel) {
            for (Surtidor surtidor : isla.getSurtidores()) {
                List<MangueraDeSurtidor> mangueras = new ArrayList<>();
                boolean algunaOperativa = false;
                for (Manguera m : surtidor.getMangueras()) {
                    Producto producto = m.getTanque().getProducto();
                    BigDecimal precio = precioPorProducto.get(producto.getId());
                    boolean operativa = operativa(isla, surtidor, m) && precio != null;
                    algunaOperativa |= operativa;
                    mangueras.add(new MangueraDeSurtidor(m.getId(), m.getNumero(), producto.getNombre(), precio,
                            operativa, m.getCodigo()));
                    if (operativa) {
                        combustibles.computeIfAbsent(producto.getId(), id -> new Combustible(id, producto.getCodigo(),
                                producto.getNombre(), nombresCortos.getOrDefault(producto.getCombustibleClave(),
                                        producto.getNombre()), producto.getUnidad(), precio, new ArrayList<>()))
                                .mangueras().add(new MangueraDeCombustible(m.getId(), m.getNumero(),
                                        surtidor.getCodigo(), m.getCodigo(),
                                        tanquesSinStock.contains(m.getTanque().getId())));
                    }
                }
                surtidores.add(new PanelTerminal.Surtidor(surtidor.getId(), surtidor.getCodigo(), isla.getCodigo(),
                        algunaOperativa ? DISPONIBLE : FUERA_DE_SERVICIO, mangueras, ultimos.get(surtidor.getId())));
            }
        }

        OffsetDateTime ahora = Fechas.ahora();
        return new PanelTerminal(TerminalDeSesion.de(enTerminal),
                new Operador(usuario.getId(), usuario.getUsername(), usuario.nombreVisible(),
                        usuario.getRol().getCodigo()),
                turnoDe(caja, ahora.toLocalTime()), terminal.getEstacion().estaBloqueada(),
                terminal.getEstacion().getBloqueoMotivo(), caja,
                combustibles.values().stream().sorted(Comparator.comparing(Combustible::nombre)).toList(), surtidores,
                ahora);
    }

    private static boolean operativa(Isla isla, Surtidor surtidor, Manguera manguera) {
        return isla.estaActiva() && surtidor.estaActivo() && manguera.estaActiva() && manguera.getTanque().estaActivo();
    }

    /** El turno de la caja abierta o, si no hay caja, el que corresponde a la hora. */
    private Turno turnoDe(CajaResponse caja, LocalTime hora) {
        return turnos.findAll().stream()
                .filter(t -> caja != null ? t.getNombre().equals(caja.turno()) : t.incluye(hora))
                .findFirst()
                .map(t -> new Turno(t.getNombre(), t.getHoraInicio(), t.getHoraFin()))
                .orElse(null);
    }

    /** El despacho más reciente de hoy en cada surtidor. */
    private Map<Integer, UltimoDespacho> ultimosDespachos(List<Integer> surtidores) {
        Map<Integer, UltimoDespacho> ultimos = new HashMap<>();
        if (surtidores.isEmpty()) {
            return ultimos;
        }
        OffsetDateTime inicioDelDia = LocalDate.now(Fechas.ZONA).atStartOfDay(Fechas.ZONA).toOffsetDateTime();
        String marcas = String.join(",", surtidores.stream().map(s -> "?").toList());
        List<Object> argumentos = new ArrayList<>(surtidores);
        argumentos.add(inicioDelDia);
        jdbc.query("""
                SELECT DISTINCT ON (m.surtidor_id) m.surtidor_id, d.fecha_hora, p.nombre, p.unidad, d.galones, d.monto
                FROM despacho d JOIN manguera m ON m.id = d.manguera_id JOIN tanque t ON t.id = d.tanque_id
                JOIN producto p ON p.id = t.producto_id
                WHERE m.surtidor_id IN (""" + marcas + ") AND d.fecha_hora >= ? "
                + "ORDER BY m.surtidor_id, d.fecha_hora DESC",
                rs -> {
                    ultimos.put(rs.getInt("surtidor_id"), new UltimoDespacho(
                            rs.getObject("fecha_hora", Timestamp.class).toInstant().atZone(Fechas.ZONA)
                                    .toOffsetDateTime(),
                            rs.getString("nombre"), rs.getBigDecimal("galones"), rs.getBigDecimal("monto"),
                            rs.getString("unidad")));
                }, argumentos.toArray());
        return ultimos;
    }
}

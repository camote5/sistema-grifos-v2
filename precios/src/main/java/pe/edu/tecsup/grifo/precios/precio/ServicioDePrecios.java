package pe.edu.tecsup.grifo.precios.precio;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.precios.calculo.Calculadora;
import pe.edu.tecsup.grifo.precios.calculo.EntradaRevision;
import pe.edu.tecsup.grifo.precios.calculo.Parametro;
import pe.edu.tecsup.grifo.precios.calculo.Revision;
import pe.edu.tecsup.grifo.precios.calculo.Revisor;
import pe.edu.tecsup.grifo.precios.comun.Fechas;
import pe.edu.tecsup.grifo.precios.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.precios.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.precios.lista.BuscadorDeColumna;
import pe.edu.tecsup.grifo.precios.lista.Tabla;
import pe.edu.tecsup.grifo.precios.lista.ValorLista;
import pe.edu.tecsup.grifo.precios.salida.EventoSalida;
import pe.edu.tecsup.grifo.precios.salida.EventoSalidaRepository;
import tools.jackson.databind.json.JsonMapper;

/**
 * Calcula, revisa y publica los precios por sede. Las filas de las sedes se bloquean (SELECT … FOR UPDATE) al
 * calcular y publicar, de modo que dos réplicas no se pisan; la unicidad (lista, sede, producto) y de la versión
 * son la última defensa.
 */
@Service
public class ServicioDePrecios {

    private static final Logger log = LoggerFactory.getLogger(ServicioDePrecios.class);
    private static final String AUTOMATICO = "AUTOMATICO";
    private static final String MANUAL = "MANUAL";
    private static final long LOCK_PUBLICAR = 7_410_001L;

    private final SedeRepository sedes;
    private final ProductoRepository productos;
    private final FuenteProductoRepository fuentes;
    private final ParametroPrecioRepository parametros;
    private final ListaPetroperuRepository listas;
    private final ValorListaRepository valoresLista;
    private final CalculoRepository calculos;
    private final PrecioPublicadoRepository publicados;
    private final EventoSalidaRepository eventos;
    private final Revisor revisor;
    private final JdbcTemplate jdbc;
    private final JsonMapper json = JsonMapper.builder().build();

    public ServicioDePrecios(SedeRepository sedes, ProductoRepository productos, FuenteProductoRepository fuentes,
            ParametroPrecioRepository parametros, ListaPetroperuRepository listas, ValorListaRepository valoresLista,
            CalculoRepository calculos, PrecioPublicadoRepository publicados, EventoSalidaRepository eventos,
            Revisor revisor, JdbcTemplate jdbc) {
        this.sedes = sedes;
        this.productos = productos;
        this.fuentes = fuentes;
        this.parametros = parametros;
        this.listas = listas;
        this.valoresLista = valoresLista;
        this.calculos = calculos;
        this.publicados = publicados;
        this.eventos = eventos;
        this.revisor = revisor;
        this.jdbc = jdbc;
    }

    // ---------- calcular ----------

    /**
     * Por cada sede activa y combustible AUTOMATICO calcula el precio de la lista y lo deja PENDIENTE (aprobado, a
     * la espera de su vigencia) o RETENIDO. Idempotente: lo que ya tiene cálculo de esa lista no se toca.
     */
    @Transactional
    public void calcularLista(Long listaId) {
        ListaPetroperu lista = listaLeida(listaId);
        List<Sede> activas = sedes.activasBloqueadas();
        List<Producto> automaticos = productos.findByModoOrderById(AUTOMATICO);
        List<ValorLista> valores = valoresDe(lista);
        BigDecimal kgPorGalon = kgPorGalon();
        OffsetDateTime ahora = Fechas.ahora();
        int nuevos = 0;
        for (Sede sede : activas) {
            for (Producto producto : automaticos) {
                if (calculos.existsByListaIdAndSedeIdAndProductoId(lista.getId(), sede.getId(), producto.getId())) {
                    continue;
                }
                Calculo calculo = new Calculo(sede.getId(), producto.getId(), lista.getId(), ahora);
                evaluar(calculo, sede, producto, lista, valores, kgPorGalon, lista.getVigenteDesde(), ahora);
                calculos.save(calculo);
                nuevos++;
            }
        }
        log.info("Lista {}: {} cálculos nuevos", lista.getNumero(), nuevos);
    }

    /** Calcula la lista leída más reciente (por si el proceso cayó entre guardarla y calcularla). Idempotente. */
    @Transactional
    public void calcularUltimaLista() {
        listas.findFirstByEstadoOrderByVigenteDesdeDescIdDesc(ListaPetroperu.LEIDA)
                .ifPresent(l -> calcularLista(l.getId()));
    }

    /**
     * Tras cambiar un parámetro: vuelve a calcular el combustible de la sede con la lista leída que ya rige, con
     * vigencia desde ahora. Como (lista, sede, producto) es único, se reescribe el mismo cálculo; queda PENDIENTE y
     * lo publica {@link #publicarPendientes(OffsetDateTime)} en la siguiente pasada (cada 30 s) o al llamarlo.
     */
    @Transactional
    public void recalcular(String codigoSede, String codigoProducto) {
        Sede sede = sedes.bloquearPorCodigo(codigoSede)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la sede " + codigoSede));
        Producto producto = productos.findByCodigo(codigoProducto)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el combustible " + codigoProducto));
        if (!AUTOMATICO.equals(producto.getModo())) {
            return;   // el manual no tiene cálculo
        }
        OffsetDateTime ahora = Fechas.ahora();
        Optional<ListaPetroperu> vigente = listas.findFirstByEstadoAndVigenteDesdeLessThanEqualOrderByVigenteDesdeDescIdDesc(
                ListaPetroperu.LEIDA, ahora);
        if (vigente.isEmpty()) {
            log.warn("Sin lista vigente: no se recalcula {} de {}", codigoProducto, codigoSede);
            return;
        }
        ListaPetroperu lista = vigente.get();
        Calculo calculo = calculos.findByListaIdAndSedeIdAndProductoId(lista.getId(), sede.getId(), producto.getId())
                .orElseGet(() -> new Calculo(sede.getId(), producto.getId(), lista.getId(), ahora));
        evaluar(calculo, sede, producto, lista, valoresDe(lista), kgPorGalon(), ahora, ahora);
        calculos.save(calculo);
    }

    /**
     * Cambia los parámetros de una sede y combustible, recalcula con la lista que ya rige y publica al instante lo
     * aprobado. Devuelve el cálculo resultante (PUBLICADO, o RETENIDO con su motivo), o vacío si no hay lista vigente.
     */
    @Transactional
    public Optional<Calculo> cambiarParametros(String codigoSede, String codigoProducto, Parametro nuevo,
            Integer usuarioId) {
        Sede sede = sedes.bloquearPorCodigo(codigoSede)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la sede " + codigoSede));
        Producto producto = productos.findByCodigo(codigoProducto)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el combustible " + codigoProducto));
        ParametroPrecio parametro = parametros.findBySedeIdAndProductoId(sede.getId(), producto.getId())
                .orElseThrow(() -> new RecursoNoEncontradoException(
                        "No hay parámetros para " + producto.getNombre() + " en la sede " + codigoSede));
        parametro.cambiar(nuevo.flete(), nuevo.margen(), nuevo.margenMinimo(), nuevo.redondeo(), nuevo.maxCambio(),
                nuevo.maxCambioDia(), nuevo.maxSaltoLista(), usuarioId, Fechas.ahora());
        parametros.save(parametro);
        recalcular(codigoSede, codigoProducto);
        publicarPendientes();
        return listas.findFirstByEstadoAndVigenteDesdeLessThanEqualOrderByVigenteDesdeDescIdDesc(
                ListaPetroperu.LEIDA, Fechas.ahora())
                .flatMap(l -> calculos.findByListaIdAndSedeIdAndProductoId(l.getId(), sede.getId(), producto.getId()));
    }

    private void evaluar(Calculo calculo, Sede sede, Producto producto, ListaPetroperu lista, List<ValorLista> valores,
            BigDecimal kgPorGalon, OffsetDateTime vigenteDesde, OffsetDateTime ahora) {
        Optional<FuenteProducto> fuente = fuentes.findByProductoId(producto.getId());
        Optional<ParametroPrecio> parametro = parametros.findBySedeIdAndProductoId(sede.getId(), producto.getId());
        if (parametro.isEmpty()) {
            calculo.resultado(null, null, Calculo.RETENIDO,
                    "Parámetros: no hay parámetros para esta sede y combustible", vigenteDesde);
            return;
        }
        Parametro p = parametro.get().aParametro();
        BigDecimal costo = null;
        if (fuente.isPresent()) {
            FuenteProducto f = fuente.get();
            costo = BuscadorDeColumna.valor(valores, Tabla.valueOf(f.getTabla()), sede.getPlanta(), f.getColumna())
                    .map(v -> Calculadora.aGalon(v, f.getUnidad(), kgPorGalon).setScale(4, RoundingMode.HALF_UP))
                    .orElse(null);
        }
        BigDecimal precio = costo == null ? null : Calculadora.precio(costo, p);
        // el vigente es el que regirá cuando entre este precio (o el de ahora si su hora ya pasó)
        OffsetDateTime referencia = vigenteDesde.isAfter(ahora) ? vigenteDesde : ahora;
        BigDecimal vigente = publicados
                .findFirstBySedeIdAndProductoIdAndVigenteDesdeLessThanEqualOrderByVersionDesc(sede.getId(),
                        producto.getId(), referencia)
                .map(PrecioPublicado::getPrecio).orElse(null);
        BigDecimal cambiosHoy = vigente == null ? null : cambiosDelDia(sede.getId(), producto.getId(), vigenteDesde);
        Revision revision = revisor.revisar(new EntradaRevision(costo, precio, vigente, cambiosHoy,
                costoAnterior(lista, sede.getId(), producto.getId()), p));
        calculo.resultado(costo, precio, revision.aprobado() ? Calculo.PENDIENTE : Calculo.RETENIDO, revision.motivo(),
                vigenteDesde);
    }

    /** El costo del cálculo de la lista leída inmediatamente anterior, para la regla «Salto de la lista». */
    private BigDecimal costoAnterior(ListaPetroperu lista, Long sedeId, Long productoId) {
        return listas
                .findFirstByEstadoAndIdNotAndVigenteDesdeLessThanEqualOrderByVigenteDesdeDescIdDesc(
                        ListaPetroperu.LEIDA, lista.getId(), lista.getVigenteDesde())
                .flatMap(anterior -> calculos.findByListaIdAndSedeIdAndProductoId(anterior.getId(), sedeId, productoId))
                .map(Calculo::getCosto)
                .orElse(null);
    }

    /** Suma de |cambio| de lo publicado en el día de Lima de {@code momento}. */
    private BigDecimal cambiosDelDia(Long sedeId, Long productoId, OffsetDateTime momento) {
        LocalDate dia = momento.atZoneSameInstant(Fechas.ZONA).toLocalDate();
        OffsetDateTime desde = Fechas.inicioDelDia(dia);
        OffsetDateTime hasta = Fechas.inicioDelDia(dia.plusDays(1));
        BigDecimal anterior = publicados
                .findFirstBySedeIdAndProductoIdAndVigenteDesdeLessThanOrderByVersionDesc(sedeId, productoId, desde)
                .map(PrecioPublicado::getPrecio).orElse(null);
        BigDecimal total = BigDecimal.ZERO;
        for (PrecioPublicado p : publicados
                .findBySedeIdAndProductoIdAndVigenteDesdeGreaterThanEqualAndVigenteDesdeLessThanOrderByVersion(
                        sedeId, productoId, desde, hasta)) {
            if (anterior != null) {
                total = total.add(p.getPrecio().subtract(anterior).abs());
            }
            anterior = p.getPrecio();
        }
        return total;
    }

    // ---------- publicar ----------

    /** Publica los PENDIENTE cuya vigencia ya llegó. Devuelve cuántos. Una segunda llamada no repite nada. */
    @Transactional
    public int publicarPendientes(OffsetDateTime ahora) {
        sedes.activasBloqueadas();   // los bloqueos primero; recién después se mira qué está pendiente
        int publicados = 0;
        for (Calculo c : calculos.pendientesHasta(ahora)) {
            publicar(c.getSedeId(), c.getProductoId(), c.getPrecio(), c.getVigenteDesde(), "AUTOMATICO", c.getId(), null,
                    null);
            c.marcar(Calculo.PUBLICADO);
            publicados++;
        }
        return publicados;
    }

    /** Lo mismo, con la hora actual. */
    @Transactional
    public int publicarPendientes() {
        return publicarPendientes(Fechas.ahora());
    }

    /** Fija el precio de un combustible MANUAL (el GNV) de una sede. Rige desde ya. */
    @Transactional
    public PrecioPublicado publicarManual(String codigoSede, String codigoProducto, BigDecimal precio,
            Integer usuarioId) {
        if (precio == null || precio.signum() <= 0) {
            throw new ReglaDeNegocioException("El precio debe ser mayor que cero");
        }
        Sede sede = sedes.bloquearPorCodigo(codigoSede)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la sede " + codigoSede));
        Producto producto = productos.findByCodigo(codigoProducto)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el combustible " + codigoProducto));
        if (!MANUAL.equals(producto.getModo())) {
            throw new ReglaDeNegocioException(
                    "El combustible " + producto.getNombre() + " es automático: su precio sale de la lista");
        }
        return publicar(sede.getId(), producto.getId(), precio, Fechas.ahora(), MANUAL, null, usuarioId, null);
    }

    /** Publica un cálculo RETENIDO con origen FORZADO. Solo si su lista ya rige. */
    @Transactional
    public PrecioPublicado forzar(Long calculoId, String motivo, Integer usuarioId) {
        // primero el bloqueo de la sede, después se lee el cálculo: otra réplica pudo forzarlo mientras esperábamos
        List<Long> sedeDelCalculo = jdbc.queryForList("SELECT sede_id FROM calculo WHERE id = ?", Long.class, calculoId);
        if (sedeDelCalculo.isEmpty()) {
            throw new RecursoNoEncontradoException("No existe el cálculo " + calculoId);
        }
        sedes.bloquearPorCodigo(sedes.findById(sedeDelCalculo.get(0)).orElseThrow().getCodigo());
        Calculo calculo = calculos.findById(calculoId).orElseThrow();
        if (!Calculo.RETENIDO.equals(calculo.getResultado())) {
            throw new ReglaDeNegocioException("Solo se puede forzar un precio retenido");
        }
        if (calculo.getPrecio() == null) {
            throw new ReglaDeNegocioException("Este cálculo no tiene precio: falta el dato en la lista");
        }
        OffsetDateTime ahora = Fechas.ahora();
        if (calculo.getVigenteDesde().isAfter(ahora)) {
            throw new ReglaDeNegocioException("La lista de este cálculo todavía no está vigente");
        }
        PrecioPublicado publicado = publicar(calculo.getSedeId(), calculo.getProductoId(), calculo.getPrecio(), ahora,
                "FORZADO", calculo.getId(), usuarioId, motivo);
        calculo.marcar(Calculo.FORZADO);
        return publicado;
    }

    /** Graba el precio con su versión y su evento de salida, en la transacción en curso. */
    private PrecioPublicado publicar(Long sedeId, Long productoId, BigDecimal precio, OffsetDateTime vigenteDesde,
            String origen, Long calculoId, Integer usuarioId, String motivo) {
        // Una publicación a la vez en todo el servicio: la versión se toma y se confirma en orden, así la API que
        // pide «desde la versión N» nunca se salta una que otra transacción aún no confirmó.
        jdbc.query("SELECT pg_advisory_xact_lock(?)", rs -> {
        }, LOCK_PUBLICAR);
        long version = jdbc.queryForObject("SELECT nextval('version_precios')", Long.class);
        OffsetDateTime ahora = Fechas.ahora();
        PrecioPublicado publicado = publicados.save(new PrecioPublicado(sedeId, productoId,
                precio.setScale(2, RoundingMode.HALF_UP), version, vigenteDesde, origen, calculoId, usuarioId, motivo,
                ahora));
        Map<String, Object> datos = new LinkedHashMap<>();
        datos.put("sede", sedes.findById(sedeId).orElseThrow().getCodigo());
        datos.put("producto", productos.findById(productoId).orElseThrow().getCodigo());
        datos.put("precio", publicado.getPrecio());
        datos.put("version", version);
        datos.put("vigenteDesde", Fechas.enLima(vigenteDesde).toString());
        datos.put("origen", origen);
        eventos.save(new EventoSalida(version, EventoSalida.PRECIO_PUBLICADO, json.writeValueAsString(datos), ahora));
        return publicado;
    }

    // ---------- consultar ----------

    /** El precio vigente: el de mayor versión cuya vigencia ya llegó. */
    @Transactional(readOnly = true)
    public Optional<PrecioPublicado> vigente(String codigoSede, String codigoProducto, OffsetDateTime ahora) {
        Optional<Sede> sede = sedes.findByCodigo(codigoSede);
        Optional<Producto> producto = productos.findByCodigo(codigoProducto);
        if (sede.isEmpty() || producto.isEmpty()) {
            return Optional.empty();
        }
        return publicados.findFirstBySedeIdAndProductoIdAndVigenteDesdeLessThanEqualOrderByVersionDesc(
                sede.get().getId(), producto.get().getId(), ahora);
    }

    // ---------- apoyo ----------

    private ListaPetroperu listaLeida(Long listaId) {
        ListaPetroperu lista = listas.findById(listaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la lista " + listaId));
        if (!ListaPetroperu.LEIDA.equals(lista.getEstado())) {
            throw new ReglaDeNegocioException("La lista " + listaId + " no se pudo leer: no se calcula con ella");
        }
        return lista;
    }

    private List<ValorLista> valoresDe(ListaPetroperu lista) {
        return valoresLista.findByListaId(lista.getId()).stream()
                .map(v -> new ValorLista(Tabla.valueOf(v.getTabla()), v.getPlanta(), v.getColumna(), v.getValor()))
                .toList();
    }

    private BigDecimal kgPorGalon() {
        return jdbc.queryForObject("SELECT valor FROM ajuste WHERE clave = 'kg_por_galon'", BigDecimal.class);
    }
}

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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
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
    private final PrecioEmergenciaRepository emergencias;
    private final Revisor revisor;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaccion;
    private final JsonMapper json = JsonMapper.builder().build();

    public ServicioDePrecios(SedeRepository sedes, ProductoRepository productos, FuenteProductoRepository fuentes,
            ParametroPrecioRepository parametros, ListaPetroperuRepository listas, ValorListaRepository valoresLista,
            CalculoRepository calculos, PrecioPublicadoRepository publicados, EventoSalidaRepository eventos,
            PrecioEmergenciaRepository emergencias, Revisor revisor, JdbcTemplate jdbc,
            PlatformTransactionManager tx) {
        this.sedes = sedes;
        this.productos = productos;
        this.fuentes = fuentes;
        this.parametros = parametros;
        this.listas = listas;
        this.valoresLista = valoresLista;
        this.calculos = calculos;
        this.publicados = publicados;
        this.eventos = eventos;
        this.emergencias = emergencias;
        this.revisor = revisor;
        this.jdbc = jdbc;
        this.transaccion = new TransactionTemplate(tx);
    }

    // ---------- calcular ----------

    /**
     * Por cada sede activa y combustible AUTOMATICO calcula el precio de la lista y lo deja PENDIENTE (aprobado, a
     * la espera de su vigencia) o RETENIDO. Idempotente: lo que ya tiene cálculo de esa lista no se toca.
     */
    @Transactional
    public void calcularLista(Long listaId) {
        ListaPetroperu lista = listaLeida(listaId);
        sedes.todasBloqueadas();
        OffsetDateTime ahora = Fechas.ahora();
        Optional<ListaPetroperu> reemplazo = reemplazadaPor(lista, ahora);
        if (reemplazo.isPresent()) {
            log.warn("La lista {} es anterior a la que rige ({}): se guarda pero no se aplica", lista.getNumero(),
                    reemplazo.get().getNumero());
            return;
        }
        List<Sede> activas = sedes.activasBloqueadas();
        List<Producto> automaticos = productos.findByModoOrderById(AUTOMATICO);
        List<ValorLista> valores = valoresDe(lista);
        BigDecimal kgPorGalon = kgPorGalon();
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

    /**
     * Calcula la lista que rige y las futuras que ya están leídas (por si el proceso cayó entre guardar y calcular, o
     * si hay una sede nueva). Idempotente: no toca lo que ya tiene cálculo.
     */
    @Transactional
    public void calcularUltimaLista() {
        OffsetDateTime desde = listaQueRige(Fechas.ahora())
                .map(ListaPetroperu::getVigenteDesde).orElse(OffsetDateTime.parse("1970-01-01T00:00:00Z"));
        listas.findByEstadoAndVigenteDesdeGreaterThanEqualOrderByVigenteDesdeAscIdAsc(ListaPetroperu.LEIDA, desde)
                .forEach(l -> calcularLista(l.getId()));
    }

    /**
     * Tras cambiar un parámetro: vuelve a calcular el combustible de la sede con la lista leída que ya rige, con
     * vigencia desde ahora. Si el cálculo de esa lista aún no se publicó (PENDIENTE o RETENIDO) se reescribe; si ya
     * se publicó o se forzó, queda como estaba y se crea un cálculo nuevo. Queda PENDIENTE y lo publica {@link #publicarPendientes(OffsetDateTime)} en la siguiente pasada (cada 30 s) o al llamarlo.
     */
    @Transactional
    public void recalcular(String codigoSede, String codigoProducto) {
        sedes.todasBloqueadas();
        Sede sede = sedes.bloquearPorCodigo(codigoSede)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la sede " + codigoSede));
        Producto producto = productos.findByCodigo(codigoProducto)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el combustible " + codigoProducto));
        if (!AUTOMATICO.equals(producto.getModo())) {
            return;   // el manual no tiene cálculo
        }
        OffsetDateTime ahora = Fechas.ahora();
        Optional<ListaPetroperu> vigente = listaQueRige(ahora);
        if (vigente.isEmpty()) {
            log.warn("Sin lista vigente: no se recalcula {} de {}", codigoProducto, codigoSede);
            return;
        }
        ListaPetroperu lista = vigente.get();
        Optional<Calculo> ultimo = calculos.findFirstByListaIdAndSedeIdAndProductoIdOrderByIdDesc(lista.getId(),
                sede.getId(), producto.getId());
        // lo ya publicado o forzado no se reescribe: el recálculo es un cálculo nuevo
        Calculo calculo = ultimo.isEmpty()
                ? new Calculo(sede.getId(), producto.getId(), lista.getId(), ahora)
                : abierto(ultimo.get())
                        ? ultimo.get()
                        : Calculo.recalculo(sede.getId(), producto.getId(), lista.getId(), ahora);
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
        sedes.todasBloqueadas();   // todas, en orden: así no se abraza con la publicación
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
        return listaQueRige(Fechas.ahora())
                .flatMap(l -> calculos.findFirstByListaIdAndSedeIdAndProductoIdOrderByIdDesc(l.getId(), sede.getId(),
                        producto.getId()));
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
        Optional<PrecioEmergencia> emergencia = emergencias.findBySedeIdAndProductoIdAndEstado(sede.getId(),
                producto.getId(), PrecioEmergencia.VIGENTE);
        if (emergencia.isPresent() && !esListaNuevaParaLaEmergencia(lista, emergencia.get())) {
            // el dueño fijó el precio a mano: recalcular la misma lista (o una anterior) no lo pisa
            calculo.resultado(costo, precio, Calculo.RETENIDO, "Precio de emergencia en vigor (S/ "
                    + emergencia.get().getPrecio().toPlainString() + "): se mantiene hasta que llegue una lista nueva que "
                    + "pase la revisión, o hasta que el dueño lo libere", vigenteDesde);
            return;
        }
        if (emergencia.isPresent()) {
            // Lista nueva tras una emergencia (N2): los topes se miden contra el ÚLTIMO PRECIO AUTOMÁTICO publicado, no
            // contra el que fijó el dueño; y el salto de la lista, contra la última lista que traía el dato.
            if (costo != null && precio != null) {
                BigDecimal referencia = publicados
                        .findFirstBySedeIdAndProductoIdAndOrigenInOrderByVersionDesc(sede.getId(), producto.getId(),
                                List.of("AUTOMATICO", "FORZADO"))
                        .map(PrecioPublicado::getPrecio).orElse(null);
                BigDecimal costoConocido = ultimoCostoConocido(lista, sede.getId(), producto.getId());
                if (referencia == null && costoConocido == null) {
                    calculo.resultado(costo, precio, Calculo.RETENIDO,
                            "Sin referencia para comparar tras una emergencia", vigenteDesde);
                    return;
                }
                // sin precio automático previo solo rige el salto de la lista: se compara el precio consigo mismo
                BigDecimal vigenteDeReferencia = referencia == null ? precio : referencia;
                Revision revisionNueva = revisor.revisar(new EntradaRevision(costo, precio, vigenteDeReferencia,
                        BigDecimal.ZERO, costoConocido, p));
                calculo.resultado(costo, precio, revisionNueva.aprobado() ? Calculo.PENDIENTE : Calculo.RETENIDO,
                        revisionNueva.motivo(), vigenteDesde);
            } else {
                Revision sinDato = revisor.revisar(new EntradaRevision(costo, precio, null, BigDecimal.ZERO, null, p));
                calculo.resultado(costo, precio, Calculo.RETENIDO, sinDato.motivo(), vigenteDesde);
            }
            return;
        }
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
        return listas.findByEstadoAndVigenteDesdeLessThanEqual(ListaPetroperu.LEIDA, lista.getVigenteDesde()).stream()
                .filter(o -> !o.getId().equals(lista.getId()) && !esPosterior(o, lista)).max(ORDEN)
                .flatMap(anterior -> calculos.findFirstByListaIdAndSedeIdAndProductoIdOrderByIdDesc(anterior.getId(), sedeId,
                        productoId))
                .map(Calculo::getCosto)
                .orElse(null);
    }

    /** El costo del último cálculo, de una lista leída anterior a esta, que sí traía el dato (null si no hay ninguno). */
    private BigDecimal ultimoCostoConocido(ListaPetroperu lista, Long sedeId, Long productoId) {
        return listas.findByEstadoAndVigenteDesdeLessThanEqual(ListaPetroperu.LEIDA, lista.getVigenteDesde()).stream()
                .filter(o -> !o.getId().equals(lista.getId()) && !esPosterior(o, lista))
                .sorted(ORDEN.reversed())
                .map(o -> calculos.findFirstByListaIdAndSedeIdAndProductoIdOrderByIdDesc(o.getId(), sedeId, productoId)
                        .map(Calculo::getCosto).orElse(null))
                .filter(java.util.Objects::nonNull).findFirst().orElse(null);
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

    /**
     * Publica los PENDIENTE cuya vigencia ya llegó. Devuelve cuántos. Antes de publicar cada uno vuelve a revisarlo
     * con los parámetros, el precio vigente y los cambios del día de ESTE momento (no los del cálculo): si ya no pasa,
     * queda RETENIDO con su motivo. Una lista reemplazada por otra más nueva que ya rige tampoco se publica.
     * Cada cálculo va en su propia transacción: si uno falla se registra y se sigue con los demás (m6). Si quien llama
     * ya tiene una transacción abierta (cambiar parámetros, liberar), todo va en ella y un fallo la deshace.
     */
    public int publicarPendientes(OffsetDateTime ahora) {
        boolean propia = !TransactionSynchronizationManager.isActualTransactionActive();
        BigDecimal kgPorGalon = kgPorGalon();
        Map<Long, List<ValorLista>> valoresPorLista = new java.util.HashMap<>();
        int publicados = 0;
        for (Long id : calculos.pendientesHasta(ahora).stream().map(Calculo::getId).toList()) {
            try {
                Boolean salio = transaccion.execute(s -> publicarUno(id, ahora, kgPorGalon, valoresPorLista));
                if (Boolean.TRUE.equals(salio)) {
                    publicados++;
                }
            } catch (RuntimeException e) {
                if (!propia) {
                    throw e;
                }
                log.error("No se pudo publicar el cálculo {}: se sigue con los demás y se reintenta en la próxima pasada",
                        id, e);
            }
        }
        return publicados;
    }

    private boolean publicarUno(Long calculoId, OffsetDateTime ahora, BigDecimal kgPorGalon,
            Map<Long, List<ValorLista>> valoresPorLista) {
        sedes.todasBloqueadas();   // los bloqueos primero; recién después se mira el estado del cálculo
        Calculo c = calculos.findById(calculoId).orElse(null);
        if (c == null || !Calculo.PENDIENTE.equals(c.getResultado())) {
            return false;   // otra réplica ya lo publicó o lo retuvo
        }
        ListaPetroperu lista = listas.findById(c.getListaId()).orElseThrow();
        Optional<ListaPetroperu> reemplazo = reemplazadaPor(lista, ahora);
        if (reemplazo.isPresent()) {
            c.resultado(c.getCosto(), c.getPrecio(), Calculo.RETENIDO, "Lista anterior a la vigente: "
                    + lista.getNumero() + " fue reemplazada por " + reemplazo.get().getNumero(), c.getVigenteDesde());
            return false;
        }
        Sede sede = sedes.findById(c.getSedeId()).orElseThrow();
        Producto producto = productos.findById(c.getProductoId()).orElseThrow();
        List<ValorLista> valores = valoresPorLista.computeIfAbsent(lista.getId(), id -> valoresDe(lista));
        evaluar(c, sede, producto, lista, valores, kgPorGalon, c.getVigenteDesde(), ahora);
        if (!Calculo.PENDIENTE.equals(c.getResultado())) {
            log.warn("{} {}: retenido al publicar: {}", sede.getCodigo(), producto.getCodigo(), c.getMotivo());
            return false;
        }
        Optional<PrecioEmergencia> emergencia = emergencias.findBySedeIdAndProductoIdAndEstado(c.getSedeId(),
                c.getProductoId(), PrecioEmergencia.VIGENTE);
        String motivoDeReanudacion = emergencia.map(e -> "Reanuda el modo automático: la lista " + lista.getNumero()
                + " pasó la revisión (emergencia de S/ " + e.getPrecio().toPlainString() + " del "
                + Fechas.enLima(e.getCreadoEn()).toLocalDate() + ": " + e.getMotivo() + ")").orElse(null);
        PrecioPublicado publicado = publicar(c.getSedeId(), c.getProductoId(), c.getPrecio(), c.getVigenteDesde(),
                "AUTOMATICO", c.getId(), null, motivoDeReanudacion);
        emergencia.ifPresent(e -> e.terminar(PrecioEmergencia.REANUDADO, ahora, null, motivoDeReanudacion,
                publicado.getVersion()));
        c.marcar(Calculo.PUBLICADO);
        return true;
    }

    /** Lo mismo, con la hora actual. */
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
        sedes.todasBloqueadas();
        Sede sede = sedes.bloquearPorCodigo(codigoSede)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la sede " + codigoSede));
        Producto producto = productos.findByCodigo(codigoProducto)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el combustible " + codigoProducto));
        if (!MANUAL.equals(producto.getModo())) {
            throw new ReglaDeNegocioException(
                    "El combustible " + producto.getNombre() + " es automático: su precio sale de la lista");
        }
        PrecioPublicado publicado = publicar(sede.getId(), producto.getId(), precio, Fechas.ahora(), MANUAL, null,
                usuarioId, null);
        terminarEmergencia(sede.getId(), producto.getId(), PrecioEmergencia.LIBERADO,
                "Reemplazada por un precio manual", usuarioId, publicado.getVersion());
        return publicado;
    }

    /** Publica un cálculo RETENIDO con origen FORZADO. Solo si su lista ya rige. */
    @Transactional
    public PrecioPublicado forzar(Long calculoId, String motivo, Integer usuarioId) {
        // primero el bloqueo de la sede, después se lee el cálculo: otra réplica pudo forzarlo mientras esperábamos
        List<Long> sedeDelCalculo = jdbc.queryForList("SELECT sede_id FROM calculo WHERE id = ?", Long.class, calculoId);
        if (sedeDelCalculo.isEmpty()) {
            throw new RecursoNoEncontradoException("No existe el cálculo " + calculoId);
        }
        sedes.todasBloqueadas();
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
        ListaPetroperu listaDelCalculo = listas.findById(calculo.getListaId()).orElseThrow();
        reemplazadaPor(listaDelCalculo, ahora).ifPresent(nueva -> {
            throw new ReglaDeNegocioException("La lista " + listaDelCalculo.getNumero()
                    + " ya fue reemplazada por " + nueva.getNumero() + ": no se fuerza un precio de una lista vieja");
        });
        Optional<PrecioEmergencia> emergencia = emergencias.findBySedeIdAndProductoIdAndEstado(calculo.getSedeId(),
                calculo.getProductoId(), PrecioEmergencia.VIGENTE);
        if (emergencia.isPresent() && !esListaNuevaParaLaEmergencia(listaDelCalculo, emergencia.get())) {
            throw new ReglaDeNegocioException("Hay un precio de emergencia en vigor para este combustible: libérelo "
                    + "antes de forzar un cálculo de la lista anterior");
        }
        PrecioPublicado publicado = publicar(calculo.getSedeId(), calculo.getProductoId(), calculo.getPrecio(), ahora,
                "FORZADO", calculo.getId(), usuarioId, motivo);
        calculo.marcar(Calculo.FORZADO);
        emergencia.ifPresent(e -> e.terminar(PrecioEmergencia.LIBERADO, ahora, usuarioId,
                "Reemplazada por el cálculo forzado " + calculo.getId(), publicado.getVersion()));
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
        if (motivo != null) {
            datos.put("motivo", motivo);
        }
        eventos.save(new EventoSalida(version, EventoSalida.PRECIO_PUBLICADO, json.writeValueAsString(datos), ahora));
        return publicado;
    }

    // ---------- emergencia: el dueño es la última instancia ----------

    /** Lo que sale de fijar un precio de emergencia: el precio publicado, el anterior y una advertencia si se aleja. */
    public record ResultadoEmergencia(PrecioPublicado publicado, BigDecimal precioAnterior, String advertencia) {
    }

    /**
     * Fija a mano el precio de CUALQUIER combustible de una sede (origen MANUAL_EMERGENCIA), con motivo, auditado y
     * publicado por la vía normal (versión y evento). Los topes de cambio del revisor no lo bloquean: si el precio se
     * aleja más del máximo configurado del último publicado, solo se advierte. Queda en vigor hasta que llegue una
     * lista nueva que pase el revisor (el automático vuelve solo) o el dueño lo libere.
     */
    /**
     * El precio de emergencia del dueño, con los topes que evitan un error de dedo (16.50 escrito como 1.65). Se
     * compara con el último precio publicado, igual al subir que al bajar:
     * dentro del máximo configurado se publica; por encima hace falta {@code confirmado}; y desde
     * {@link #REPETIR_DESDE_PCT} % hace falta haberlo escrito dos veces ({@code precioRepetido}). Nunca se rechaza por
     * el tamaño del salto: el dueño es la última instancia.
     */
    @Transactional
    public ResultadoEmergencia publicarEmergencia(String codigoSede, String codigoProducto, BigDecimal precio,
            String motivo, Integer usuarioId, boolean confirmado, BigDecimal precioRepetido) {
        if (precio == null || precio.signum() <= 0) {
            throw new ReglaDeNegocioException("El precio debe ser mayor que cero");
        }
        sedes.todasBloqueadas();
        Sede sede = sedes.bloquearPorCodigo(codigoSede)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la sede " + codigoSede));
        Producto producto = productos.findByCodigo(codigoProducto)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el combustible " + codigoProducto));
        OffsetDateTime ahora = Fechas.ahora();
        BigDecimal anterior = publicados
                .findFirstBySedeIdAndProductoIdAndVigenteDesdeLessThanEqualOrderByVersionDesc(sede.getId(),
                        producto.getId(), ahora)
                .map(PrecioPublicado::getPrecio).orElse(null);
        Long listaBase = listaQueRige(ahora).map(ListaPetroperu::getId).orElse(null);
        BigDecimal nuevo = precio.setScale(2, RoundingMode.HALF_UP);
        exigirComprobacion(sede, producto, anterior, nuevo, confirmado, precioRepetido);
        PrecioPublicado publicado = publicar(sede.getId(), producto.getId(), nuevo, ahora, "MANUAL_EMERGENCIA", null,
                usuarioId, motivo);
        terminarEmergencia(sede.getId(), producto.getId(), PrecioEmergencia.REEMPLAZADO,
                "Reemplazada por otra emergencia", usuarioId, publicado.getVersion());
        emergencias.saveAndFlush(new PrecioEmergencia(sede.getId(), producto.getId(), nuevo, anterior, motivo, usuarioId,
                ahora, listaBase, publicado.getVersion()));
        String advertencia = null;
        Optional<ParametroPrecio> parametro = parametros.findBySedeIdAndProductoId(sede.getId(), producto.getId());
        if (anterior != null && parametro.isPresent()) {
            BigDecimal tope = parametro.get().getMaxCambio();
            BigDecimal diferencia = nuevo.subtract(anterior).abs();
            if (diferencia.compareTo(tope) > 0) {
                advertencia = "El precio difiere S/ " + diferencia.toPlainString() + " del último publicado (S/ "
                        + anterior.toPlainString() + "), más del máximo configurado de S/ " + tope.toPlainString()
                        + ". Se publicó igual: es una decisión del dueño";
            }
        }
        log.warn("Precio de emergencia de {} en {}: S/ {} (antes {}), por el usuario {}: {}", producto.getCodigo(),
                sede.getCodigo(), nuevo, anterior, usuarioId, motivo);
        return new ResultadoEmergencia(publicado, anterior, advertencia);
    }

    /** Desde este cambio (en %, hacia arriba o hacia abajo) el precio de emergencia se escribe dos veces. */
    static final BigDecimal REPETIR_DESDE_PCT = new BigDecimal("25");
    /** Sin máximo configurado para ese combustible, se pide confirmar desde este cambio en %. */
    static final BigDecimal CONFIRMAR_DESDE_PCT = new BigDecimal("5");

    private void exigirComprobacion(Sede sede, Producto producto, BigDecimal anterior, BigDecimal nuevo,
            boolean confirmado, BigDecimal precioRepetido) {
        if (anterior == null || anterior.signum() <= 0 || nuevo.compareTo(anterior) == 0) {
            return;   // sin precio previo no hay con qué comparar
        }
        BigDecimal diferencia = nuevo.subtract(anterior);
        BigDecimal pct = diferencia.multiply(BigDecimal.valueOf(100)).divide(anterior, 1, RoundingMode.HALF_UP);
        String salto = "Vas a " + (diferencia.signum() > 0 ? "subir" : "bajar") + " " + producto.getCodigo() + " en "
                + sede.getCodigo() + " de S/ " + anterior.toPlainString() + " a S/ " + nuevo.toPlainString() + " ("
                + (pct.signum() > 0 ? "+" : "") + pct.toPlainString() + " %)";
        if (pct.abs().compareTo(REPETIR_DESDE_PCT) >= 0) {
            boolean repetido = precioRepetido != null
                    && precioRepetido.setScale(2, RoundingMode.HALF_UP).compareTo(nuevo) == 0;
            if (!repetido) {
                throw new ConfirmacionRequeridaException(ConfirmacionRequeridaException.REPETIR, anterior, nuevo, pct,
                        salto + ". Es un cambio grande: escribe el precio otra vez para confirmarlo"
                                + (precioRepetido == null ? "" : " (los dos precios no coinciden)"));
            }
            return;
        }
        BigDecimal tope = parametros.findBySedeIdAndProductoId(sede.getId(), producto.getId())
                .map(ParametroPrecio::getMaxCambio).orElse(null);
        boolean pasaDelTope = tope != null ? diferencia.abs().compareTo(tope) > 0
                : pct.abs().compareTo(CONFIRMAR_DESDE_PCT) > 0;
        if (pasaDelTope && !confirmado) {
            throw new ConfirmacionRequeridaException(ConfirmacionRequeridaException.CONFIRMAR, anterior, nuevo, pct,
                    salto + ". ¿Confirmas?");
        }
    }

    /**
     * El dueño libera la emergencia: el modo automático vuelve a calcular con la lista que rige y el revisor decide
     * si publica. Devuelve el cálculo resultante (vacío si el combustible es manual o no hay lista vigente).
     */
    @Transactional
    public Optional<Calculo> liberarEmergencia(String codigoSede, String codigoProducto, Integer usuarioId) {
        sedes.todasBloqueadas();
        Sede sede = sedes.bloquearPorCodigo(codigoSede)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la sede " + codigoSede));
        Producto producto = productos.findByCodigo(codigoProducto)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el combustible " + codigoProducto));
        PrecioEmergencia emergencia = emergencias
                .findBySedeIdAndProductoIdAndEstado(sede.getId(), producto.getId(), PrecioEmergencia.VIGENTE)
                .orElseThrow(() -> new ReglaDeNegocioException("No hay un precio de emergencia en vigor para "
                        + producto.getNombre() + " en la sede " + codigoSede));
        emergencia.terminar(PrecioEmergencia.LIBERADO, Fechas.ahora(), usuarioId, "Liberada por el dueño", null);
        emergencias.saveAndFlush(emergencia);
        recalcular(codigoSede, codigoProducto);
        publicarPendientes();
        return listaQueRige(Fechas.ahora())
                .flatMap(l -> calculos.findFirstByListaIdAndSedeIdAndProductoIdOrderByIdDesc(l.getId(), sede.getId(),
                        producto.getId()));
    }

    private void terminarEmergencia(Long sedeId, Long productoId, String estado, String motivo, Integer usuarioId,
            Long versionFin) {
        emergencias.findBySedeIdAndProductoIdAndEstado(sedeId, productoId, PrecioEmergencia.VIGENTE).ifPresent(e -> {
            e.terminar(estado, Fechas.ahora(), usuarioId, motivo, versionFin);
            emergencias.saveAndFlush(e);
        });
    }

    /** Solo una lista posterior a la que regía al fijar la emergencia puede reanudar el modo automático. */
    private boolean esListaNuevaParaLaEmergencia(ListaPetroperu lista, PrecioEmergencia emergencia) {
        if (emergencia.getListaBaseId() == null) {
            return true;
        }
        return listas.findById(emergencia.getListaBaseId()).map(base -> esPosterior(lista, base)).orElse(true);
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

    private static boolean abierto(Calculo c) {
        return Calculo.PENDIENTE.equals(c.getResultado()) || Calculo.RETENIDO.equals(c.getResultado());
    }

    /**
     * La lista leída más nueva que ya rige y es posterior a esta (por vigencia; si empatan, por número de lista).
     * Una lista futura no reemplaza a nadie hasta su hora.
     */
    private Optional<ListaPetroperu> reemplazadaPor(ListaPetroperu lista, OffsetDateTime ahora) {
        return listas.findByEstadoAndVigenteDesdeBetween(ListaPetroperu.LEIDA, lista.getVigenteDesde(), ahora).stream()
                .filter(o -> !o.getId().equals(lista.getId()) && esPosterior(o, lista))
                .max(ORDEN);
    }

    /** El mismo orden en todas partes: vigencia, luego número COMB, luego id (m5). */
    private static final java.util.Comparator<ListaPetroperu> ORDEN = java.util.Comparator
            .comparing(ListaPetroperu::getVigenteDesde).thenComparingLong(o -> clave(o.getNumero()))
            .thenComparing(ListaPetroperu::getId);

    /** La lista leída que rige en {@code ahora}: la mayor según {@link #ORDEN} entre las ya vigentes. */
    private Optional<ListaPetroperu> listaQueRige(OffsetDateTime ahora) {
        return listas.findByEstadoAndVigenteDesdeLessThanEqual(ListaPetroperu.LEIDA, ahora).stream().max(ORDEN);
    }

    private static boolean esPosterior(ListaPetroperu a, ListaPetroperu b) {
        int porVigencia = a.getVigenteDesde().compareTo(b.getVigenteDesde());
        if (porVigencia != 0) {
            return porVigencia > 0;
        }
        int porNumero = Long.compare(clave(a.getNumero()), clave(b.getNumero()));
        return porNumero != 0 ? porNumero > 0 : a.getId() > b.getId();
    }

    private static final java.util.regex.Pattern NUMERO = java.util.regex.Pattern.compile("COMB-(\\d+)-(\\d{4})");

    /** COMB-84-2026 → año × 100000 + 84, para ordenar. */
    private static long clave(String numero) {
        java.util.regex.Matcher m = numero == null ? null : NUMERO.matcher(numero);
        return m != null && m.matches() ? Long.parseLong(m.group(2)) * 100_000L + Long.parseLong(m.group(1)) : 0L;
    }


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

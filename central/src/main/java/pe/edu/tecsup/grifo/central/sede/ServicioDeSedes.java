package pe.edu.tecsup.grifo.central.sede;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.central.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.central.comun.DatoInvalidoException;
import pe.edu.tecsup.grifo.central.comun.Fechas;
import pe.edu.tecsup.grifo.central.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.central.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.central.sede.Dtos.Confirmacion;
import pe.edu.tecsup.grifo.central.sede.Dtos.Latido;
import pe.edu.tecsup.grifo.central.sede.Dtos.OrdenDto;
import pe.edu.tecsup.grifo.central.sede.Dtos.OrdenParaLaCelda;
import pe.edu.tecsup.grifo.central.sede.Dtos.RespuestaAlLatido;
import pe.edu.tecsup.grifo.central.sede.Dtos.SedeCambio;
import pe.edu.tecsup.grifo.central.sede.Dtos.SedeConClave;
import pe.edu.tecsup.grifo.central.sede.Dtos.SedeDto;
import pe.edu.tecsup.grifo.central.sede.Dtos.SedeNueva;
import pe.edu.tecsup.grifo.central.sede.Dtos.SedeParaLaCelda;

/** El registro de sedes, su estado según el último latido y las órdenes del dueño. */
@Service
public class ServicioDeSedes {

    /** La versión del contrato del latido que este servicio habla. */
    public static final int VERSION_DEL_LATIDO = 1;
    static final int ULTIMA_SERIE = 99;

    public static final String SIN_CONEXION = "SIN_CONEXION";
    public static final String SERIE_DISTINTA = "SERIE_DISTINTA";
    public static final String BLOQUEO_SIN_APLICAR = "BLOQUEO_SIN_APLICAR";
    public static final String SINCRONIZACION_ATRASADA = "SINCRONIZACION_ATRASADA";
    /** Con envíos pendientes y sin recibir un lote en este tiempo, la sincronización se considera atrasada. */
    static final Duration ATRASO_TOLERADO = Duration.ofMinutes(10);

    private final SedeRepository sedes;
    private final OrdenRepository ordenes;
    private final ClavesDeCelda claves;
    private final Duration tolerancia;

    public ServicioDeSedes(SedeRepository sedes, OrdenRepository ordenes, ClavesDeCelda claves,
            @Value("${grifo.central.latido.tolerancia:90s}") Duration tolerancia) {
        this.sedes = sedes;
        this.ordenes = ordenes;
        this.claves = claves;
        this.tolerancia = tolerancia;
    }

    @Transactional(readOnly = true)
    public List<SedeDto> listar() {
        OffsetDateTime ahora = Fechas.ahora();
        return sedes.findAllByOrderByCodigo().stream().map(s -> dto(s, ahora)).toList();
    }

    @Transactional(readOnly = true)
    public SedeDto ver(String codigo) {
        return dto(buscar(codigo), Fechas.ahora());
    }

    @Transactional
    public SedeConClave registrar(SedeNueva nueva) {
        String codigo = normalizar(nueva.codigo());
        if (sedes.findByCodigo(codigo).isPresent()) {
            throw new DatoDuplicadoException("Ya existe la sede " + codigo);
        }
        short numero = nueva.numeroSerie() == null ? siguienteSerie() : nueva.numeroSerie().shortValue();
        sedes.findByNumeroSerie(numero).ifPresent(otra -> {
            throw new DatoDuplicadoException("El número de serie " + numero + " ya es de la sede " + otra.getCodigo());
        });
        String clave = claves.nueva();
        Sede sede = new Sede(codigo, nueva.nombre().strip(), numero, ClavesDeCelda.hash(clave));
        sede.datos(limpio(nueva.direccion()), nueva.anexo(), limpio(nueva.urlPublica()));
        return new SedeConClave(dto(sedes.save(sede), Fechas.ahora()), clave);
    }

    @Transactional
    public SedeDto corregir(String codigo, SedeCambio cambio) {
        Sede sede = buscar(codigo);
        if (cambio.nombre() != null && cambio.nombre().isBlank()) {
            throw new DatoInvalidoException("nombre: no debe estar vacío");
        }
        sede.corregir(cambio.nombre() == null ? null : cambio.nombre().strip(), limpio(cambio.direccion()), cambio.anexo(),
                limpio(cambio.urlPublica()), cambio.activa());
        return dto(sede, Fechas.ahora());
    }

    /** Cambia la clave de la celda: la anterior deja de servir en el acto. */
    @Transactional
    public SedeConClave renovarClave(String codigo) {
        Sede sede = buscar(codigo);
        String clave = claves.nueva();
        sede.nuevaClave(ClavesDeCelda.hash(clave));
        return new SedeConClave(dto(sede, Fechas.ahora()), clave);
    }

    /** El dueño bloquea o desbloquea una sede: queda como orden y la celda la recoge en su siguiente latido. */
    @Transactional
    public SedeDto cambiarBloqueo(String codigo, boolean bloquear, String motivo, String quien) {
        Sede sede = buscar(codigo);
        if (!sede.isActiva()) {
            // quedaría pendiente y se ejecutaría el día que la sede vuelva, quizá semanas después
            throw new ReglaDeNegocioException("La sede " + sede.getCodigo() + " está dada de baja: no recibe órdenes");
        }
        String texto = limpio(motivo);
        if (bloquear && texto == null) {
            throw new ReglaDeNegocioException("Indica el motivo del bloqueo");
        }
        OffsetDateTime ahora = Fechas.ahora();
        sede.pedirBloqueo(bloquear, texto);
        ordenes.save(new Orden(sede, bloquear ? Orden.BLOQUEAR : Orden.DESBLOQUEAR, bloquear ? texto : null, quien, ahora));
        return dto(sede, ahora);
    }

    @Transactional(readOnly = true)
    public List<OrdenDto> ordenesDe(String codigo) {
        return ordenes.findBySedeOrderByIdDesc(buscar(codigo), Limit.of(50)).stream()
                .map(o -> new OrdenDto(o.getId(), o.getTipo(), o.getMotivo(), Fechas.enLima(o.getCreadaEn()), o.getCreadaPor(),
                        Fechas.enLima(o.getEntregadaEn()), Fechas.enLima(o.getConfirmadaEn()), o.getResultado()))
                .toList();
    }

    /** Guarda lo que la celda informa, cierra las órdenes que confirma y le entrega las que siguen pendientes. */
    @Transactional
    public RespuestaAlLatido latido(String codigo, Latido latido) {
        Sede sede = buscar(codigo);
        OffsetDateTime ahora = Fechas.ahora();
        sede.latio(ahora, recortado(latido.versionApi(), 60), latido.ultimaVentaEn(), latido.pendientesDeEnvio(),
                latido.bloqueada(), latido.numeroSerie());
        if (latido.confirmaciones() != null && !latido.confirmaciones().isEmpty()) {
            List<Long> ids = latido.confirmaciones().stream().map(Confirmacion::orden).toList();
            // solo las de esta sede: una celda no cierra las órdenes de otra
            for (Orden orden : ordenes.findBySedeAndIdInAndConfirmadaEnIsNull(sede, ids)) {
                String resultado = latido.confirmaciones().stream().filter(c -> orden.getId().equals(c.orden()))
                        .map(Confirmacion::resultado).findFirst().orElse(null);
                orden.confirmada(ahora, recortado(resultado, 200));
            }
        }
        List<Orden> pendientes = ordenes.findBySedeAndConfirmadaEnIsNullOrderById(sede);
        pendientes.forEach(o -> o.entregada(ahora));
        return new RespuestaAlLatido(VERSION_DEL_LATIDO,
                new SedeParaLaCelda(sede.getCodigo(), sede.getNumeroSerie(), sede.isBloqueada()),
                pendientes.stream().map(o -> new OrdenParaLaCelda(o.getId(), o.getTipo(), o.getMotivo(), o.getCreadaPor())).toList());
    }

    private short siguienteSerie() {
        List<Short> usadas = sedes.findAll().stream().map(Sede::getNumeroSerie).toList();
        for (short n = 1; n <= ULTIMA_SERIE; n++) {
            if (!usadas.contains(n)) {
                return n;
            }
        }
        throw new ReglaDeNegocioException("No quedan números de serie libres");
    }

    private Sede buscar(String codigo) {
        return sedes.findByCodigo(normalizar(codigo))
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la sede " + normalizar(codigo)));
    }

    private SedeDto dto(Sede s, OffsetDateTime ahora) {
        boolean enLinea = s.getUltimoLatido() != null && s.getUltimoLatido().isAfter(ahora.minus(tolerancia));
        long pendientes = ordenes.countBySedeAndConfirmadaEnIsNull(s);
        List<String> alertas = new ArrayList<>();
        if (s.isActiva() && !enLinea) {
            alertas.add(SIN_CONEXION);
        }
        if (s.getNumeroSerieInformado() != null && s.getNumeroSerieInformado() != s.getNumeroSerie()) {
            alertas.add(SERIE_DISTINTA);
        }
        if (enLinea && s.getBloqueadaInformada() != null && s.getBloqueadaInformada() != s.isBloqueada()) {
            alertas.add(BLOQUEO_SIN_APLICAR);
        }
        // desde el último lote o, si nunca envió ninguno, desde que se registró la sede
        OffsetDateTime ultimaVez = s.getUltimoLoteEn() != null ? s.getUltimoLoteEn() : s.getCreadaEn();
        if (s.getPendientesDeEnvio() != null && s.getPendientesDeEnvio() > 0 && ultimaVez != null
                && ultimaVez.isBefore(ahora.minus(ATRASO_TOLERADO))) {
            alertas.add(SINCRONIZACION_ATRASADA);
        }
        return new SedeDto(s.getId(), s.getCodigo(), s.getNombre(), s.getDireccion(), s.getAnexo(), s.getNumeroSerie(),
                series(s.getNumeroSerie()), s.getUrlPublica(), s.isActiva(), s.isBloqueada(), s.getBloqueoMotivo(), enLinea,
                Fechas.enLima(s.getUltimoLatido()), s.getVersionApi(), Fechas.enLima(s.getUltimaVentaEn()),
                s.getPendientesDeEnvio(), s.getBloqueadaInformada(), pendientes, alertas);
    }

    /** Las cuatro series de una sede: facturas, boletas y sus notas de crédito. */
    static List<String> series(int numero) {
        return List.of(String.format("F%03d", numero), String.format("B%03d", numero), String.format("FC%02d", numero),
                String.format("BC%02d", numero));
    }

    private static String normalizar(String codigo) {
        return codigo == null ? "" : codigo.strip().toUpperCase(Locale.ROOT);
    }

    /** Lo que informa una celda se recorta en vez de rechazarse: un latido rechazado se repetiría para siempre. */
    private static String recortado(String texto, int maximo) {
        String limpio = limpio(texto);
        return limpio != null && limpio.length() > maximo ? limpio.substring(0, maximo) : limpio;
    }

    private static String limpio(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip();
    }
}

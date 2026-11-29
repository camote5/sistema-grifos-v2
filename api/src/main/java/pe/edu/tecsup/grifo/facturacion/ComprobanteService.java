package pe.edu.tecsup.grifo.facturacion;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.cliente.ClienteRepository;
import pe.edu.tecsup.grifo.comun.AccesoDenegadoException;
import pe.edu.tecsup.grifo.comun.Cursor;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.credito.LibroCredito;
import pe.edu.tecsup.grifo.estacion.EmpresaRepository;
import pe.edu.tecsup.grifo.facturacion.dto.ComprobanteDtos.ComprobanteResponse;
import pe.edu.tecsup.grifo.facturacion.dto.EnviosSunatDtos.Causa;
import pe.edu.tecsup.grifo.facturacion.dto.EnviosSunatDtos.EnviosSunatResponse;
import pe.edu.tecsup.grifo.facturacion.dto.EnviosSunatDtos.PorVencer;
import pe.edu.tecsup.grifo.facturacion.dto.EnviosSunatDtos.Rechazo;
import pe.edu.tecsup.grifo.facturacion.sunat.ConfiguracionSunat;
import pe.edu.tecsup.grifo.venta.Venta;
import pe.edu.tecsup.grifo.venta.VentaRepository;

/**
 * Comprobantes electrónicos (docs/v2/backend.md 4.3 a 4.5): se crean dentro de la transacción de
 * la venta o de la anulación, con su número ya tomado, y quedan en cola para el emisor.
 */
@Service
public class ComprobanteService {

    private final ComprobanteRepository comprobantes;
    private final SerieComprobanteRepository series;
    private final Correlativos correlativos;
    private final VentaRepository ventas;
    private final ClienteRepository clientes;
    private final ArchivoComprobanteRepository archivos;
    private final JdbcTemplate jdbc;
    private final ConfiguracionSunat sunat;
    private final ProveedorElectronico proveedor;
    private final EmpresaRepository empresas;
    private final LibroCredito libro;

    public ComprobanteService(ComprobanteRepository comprobantes, SerieComprobanteRepository series,
            Correlativos correlativos, VentaRepository ventas, ClienteRepository clientes,
            ArchivoComprobanteRepository archivos, JdbcTemplate jdbc, ConfiguracionSunat sunat,
            ProveedorElectronico proveedor, EmpresaRepository empresas, LibroCredito libro) {
        this.comprobantes = comprobantes;
        this.series = series;
        this.correlativos = correlativos;
        this.ventas = ventas;
        this.clientes = clientes;
        this.archivos = archivos;
        this.jdbc = jdbc;
        this.sunat = sunat;
        this.proveedor = proveedor;
        this.empresas = empresas;
        this.libro = libro;
    }

    /** Crea la factura o boleta de la venta, en su misma transacción (la llama VentaService). */
    @Transactional
    public Comprobante emitir(Venta venta, TipoComprobante tipo, DatosCliente cliente, Short estacionId,
            Integer usuarioId, OffsetDateTime ahora) {
        SerieComprobante serie = serieActiva(estacionId, tipo.codigo(), tipo.letraSerie(),
                tipo == TipoComprobante.FACTURA ? "facturas" : "boletas");
        int numero = correlativos.siguiente(serie.getId());
        return comprobantes.save(new Comprobante(venta, serie, numero, ahora, cliente, venta.getSubtotal(),
                venta.getIgv(), venta.getTotal(), null, null, null, usuarioId));
    }

    /**
     * Anula un comprobante aceptado con una nota de crédito por el total. En la misma transacción
     * la venta queda anulada y, si fue a crédito, el monto vuelve a la línea del cliente. El
     * comprobante original pasa a ANULADO cuando SUNAT acepta la nota.
     */
    @Transactional
    public Long anularConNotaDeCredito(Long id, String motivo, String descripcion, Sesion sesion) {
        Comprobante original = comprobantes.paraActualizar(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el comprobante " + id));
        if (TipoComprobante.NOTA_CREDITO.codigo().equals(original.getTipo())) {
            throw new ReglaDeNegocioException("Una nota de crédito no se anula con otra nota de crédito");
        }
        if (!original.esValidoAnteSunat()) {
            throw new ReglaDeNegocioException("Solo se anula un comprobante aceptado por SUNAT; "
                    + original.numeroCompleto() + " está " + original.getEstado());
        }
        if ("02".equals(motivo) && !TipoComprobante.FACTURA.codigo().equals(original.getTipo())) {
            throw new ReglaDeNegocioException("El motivo 02 (error en el RUC) solo aplica a facturas");
        }
        if (comprobantes.notaDeCreditoDe(id).isPresent()) {
            throw new DatoDuplicadoException("El comprobante " + original.numeroCompleto()
                    + " ya tiene una nota de crédito");
        }
        Venta venta = ventas.paraActualizar(original.getVenta().getId()).orElseThrow();
        OffsetDateTime ahora = Fechas.ahora();
        SerieComprobante serie = serieActiva(original.getSerieComprobante().getEstacion().getId(),
                TipoComprobante.NOTA_CREDITO.codigo(), original.getSerie().charAt(0), "notas de crédito");
        int numero = correlativos.siguiente(serie.getId());
        Comprobante nota = comprobantes.save(new Comprobante(venta, serie, numero, ahora, original.cliente(),
                original.getGravada(), original.getIgv(), original.getTotal(), original, motivo, descripcion.trim(),
                sesion.usuarioId()));
        venta.anular(sesion.usuarioId(), descripcion.trim(), ahora);
        BigDecimal credito = venta.montoACredito();
        if (credito.signum() > 0 && venta.getCliente() != null) {
            libro.anularConsumo(clientes.paraActualizar(venta.getCliente().getId()).orElseThrow(), venta, credito, ahora);
        }
        return nota.getId();
    }

    /** Pone el comprobante primero en la cola; el controlador lo intenta enviar enseguida. */
    @Transactional
    public void reintentar(Long id) {
        Comprobante comprobante = comprobantes.paraActualizar(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el comprobante " + id));
        if (!comprobante.enCola()) {
            throw new ReglaDeNegocioException("El comprobante " + comprobante.numeroCompleto()
                    + " no está en cola; su estado es " + comprobante.getEstado());
        }
        // Si otro hilo lo está enviando ahora, reintentar daría un segundo envío en paralelo.
        OffsetDateTime ahora = Fechas.ahora();
        if (Comprobante.ENVIADO.equals(comprobante.getEstado()) && comprobante.getEnviadoEn() != null
                && comprobante.getEnviadoEn().plus(proveedor.tiempoMaximo()).isAfter(ahora)) {
            throw new ReglaDeNegocioException("El comprobante " + comprobante.numeroCompleto()
                    + " se está enviando a SUNAT ahora; espera unos segundos");
        }
        comprobante.reintentarDesde(ahora);
    }

    /** Una parte de la lista de comprobantes y el cursor para pedir la siguiente (nulo si no hay más). */
    public record Parte(List<ComprobanteResponse> comprobantes, Cursor siguiente) {
    }

    /**
     * Comprobantes de un día (si no se indica, el del cursor o hoy). Un operador solo ve los de sus ventas (se filtra en la
     * consulta, para que cada parte llegue llena). Con límite devuelve esa cantidad, los más nuevos primero,
     * y el cursor de la siguiente parte si quedan más; antesDe es el cursor de la parte anterior.
     */
    @Transactional(readOnly = true)
    public Parte listar(LocalDate fecha, String estado, String tipo, Short estacionId, Integer limite,
            Cursor antesDe, Sesion sesion) {
        Integer operador = "OPERADOR".equals(sesion.rol()) ? sesion.usuarioId() : null;
        OffsetDateTime enCursor = null;
        if (antesDe != null) {
            try {
                enCursor = OffsetDateTime.parse(antesDe.clave());
            } catch (DateTimeParseException e) {
                throw new ReglaDeNegocioException(Cursor.INVALIDO);
            }
        }
        // Sin fecha, el día del cursor: una lista abierta antes de la medianoche sigue en su día.
        LocalDate dia = fecha != null ? fecha
                : enCursor != null ? Cursor.diaReciente(enCursor) : LocalDate.now(Fechas.ZONA);
        OffsetDateTime desde = dia.atStartOfDay(Fechas.ZONA).toOffsetDateTime();
        OffsetDateTime hasta = desde.plusDays(1);
        // Sin cursor, "antes del final del día" equivale a no acotar.
        OffsetDateTime antesDeFecha = hasta;
        long antesDeId = Long.MAX_VALUE;
        if (enCursor != null) {
            antesDeFecha = enCursor;
            // Un cursor verdadero cae dentro del día pedido; uno alterado no debe llegar a la base.
            if (antesDeFecha.isBefore(desde) || antesDeFecha.isAfter(hasta)) {
                throw new ReglaDeNegocioException(Cursor.INVALIDO);
            }
            antesDeId = antesDe.id();
        }
        // Pide una fila de más: si llega, hay otra parte.
        Limit tope = limite == null ? Limit.unlimited() : Limit.of(limite + 1);
        List<Comprobante> filas = comprobantes.buscar(desde, hasta, estado, tipo, estacionId, operador,
                antesDeFecha, antesDeId, tope);
        Cursor siguiente = null;
        if (limite != null && filas.size() > limite) {
            filas = filas.subList(0, limite);
            Comprobante ultimo = filas.getLast();
            siguiente = new Cursor(ultimo.getFechaEmision().toString(), ultimo.getId());
        }
        return new Parte(filas.stream().map(ComprobanteResponse::de).toList(), siguiente);
    }

    @Transactional(readOnly = true)
    public ComprobanteResponse buscar(Long id, Sesion sesion) {
        Comprobante comprobante = comprobantes.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el comprobante " + id));
        if (!puedeVer(comprobante, sesion)) {
            throw new AccesoDenegadoException("Solo puedes ver los comprobantes de tus ventas");
        }
        return ComprobanteResponse.de(comprobante);
    }

    private static final Pattern NUMERO = Pattern.compile("^([A-Za-z0-9]{4})\\s*-\\s*0*(\\d{1,8})$");

    /** Un comprobante por su número, con o sin ceros: F001-312 o F001-00000312. */
    @Transactional(readOnly = true)
    public List<ComprobanteResponse> porNumero(String numero, Sesion sesion) {
        Matcher partes = NUMERO.matcher(numero.trim());
        if (!partes.matches()) {
            return List.of();
        }
        return comprobantes.porNumero(partes.group(1).toUpperCase(), Integer.parseInt(partes.group(2))).stream()
                .filter(c -> puedeVer(c, sesion))
                .map(ComprobanteResponse::de)
                .toList();
    }

    /** El XML firmado y el CDR guardados (V18). */
    @Transactional(readOnly = true)
    public ArchivoComprobante archivo(Long id) {
        return archivos.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("El comprobante " + id + " no tiene XML guardado"));
    }

    /**
     * Cola, dudas, plazos por vencer y rechazos recientes de los envíos a SUNAT. El plazo vence al
     * inicio del día emisión + plazo + 1 (hora de Lima); las notas siguen al tipo que referencian.
     */
    @Transactional(readOnly = true)
    public EnviosSunatResponse envios(Short estacionId) {
        OffsetDateTime ahora = Fechas.ahora();
        List<Map<String, Object>> filas = jdbc.queryForList("""
                SELECT k.id, k.tipo, k.serie, k.numero, k.fecha_emision, k.estado, k.codigo_respuesta,
                       k.mensaje_respuesta, k.en_duda_desde, k.causa_espera, r.tipo AS tipo_ref,
                       (a.comprobante_id IS NOT NULL) AS firmado
                FROM comprobante k JOIN serie_comprobante s ON s.id = k.serie_id
                LEFT JOIN comprobante r ON r.id = k.comprobante_ref_id
                LEFT JOIN comprobante_archivo a ON a.comprobante_id = k.id
                WHERE (k.estado IN ('PENDIENTE', 'ENVIADO') OR (k.estado = 'RECHAZADO' AND k.fecha_emision >= ?))
                  AND (CAST(? AS smallint) IS NULL OR s.estacion_id = ?)
                ORDER BY k.fecha_emision""", ahora.minusDays(8), estacionId, estacionId);
        boolean faltanDatosEmpresa = empresas.unica().isEmpty();
        long rechazadosSinResolver = jdbc.queryForObject("""
                SELECT count(*) FROM comprobante k JOIN serie_comprobante s ON s.id = k.serie_id
                WHERE k.estado = 'RECHAZADO' AND (CAST(? AS smallint) IS NULL OR s.estacion_id = ?)""",
                Long.class, estacionId, estacionId);
        long enCola = 0;
        long enDuda = 0;
        long sinFirmar = 0;
        OffsetDateTime colaDesde = null;
        List<PorVencer> vencen = new ArrayList<>();
        List<PorVencer> vencidos = new ArrayList<>();
        List<Rechazo> rechazos = new ArrayList<>();
        Map<String, Causa> causas = new LinkedHashMap<>();
        for (Map<String, Object> f : filas) {
            Long id = ((Number) f.get("id")).longValue();
            String estado = (String) f.get("estado");
            String tipo = ((String) f.get("tipo")).trim();
            String numero = ((String) f.get("serie")).trim() + "-"
                    + String.format("%08d", ((Number) f.get("numero")).intValue());
            OffsetDateTime emision = Fechas.enPeru(fecha(f.get("fecha_emision")));
            if (Comprobante.PENDIENTE.equals(estado) || Comprobante.ENVIADO.equals(estado)) {
                enCola++;
                colaDesde = colaDesde == null ? emision : colaDesde;
                // Filas por fecha de emisión: la primera de cada causa es la más antigua, la última la más reciente.
                String causa = f.get("causa_espera") == null ? "SIN_INTENTAR" : (String) f.get("causa_espera");
                Causa previa = causas.get(causa);
                causas.put(causa, new Causa(causa, previa == null ? 1 : previa.cantidad() + 1,
                        previa == null ? emision : previa.desde(), (String) f.get("mensaje_respuesta"), numero));
                // Sin datos de la empresa no se firma nada: eso tiene su propia alerta, no la del certificado.
                if (proveedor.firmaLocal() && !faltanDatosEmpresa && !Boolean.TRUE.equals(f.get("firmado"))) {
                    sinFirmar++;
                }
            }
            if (f.get("en_duda_desde") != null) {
                enDuda++;
            }
            String tipoRef = f.get("tipo_ref") == null ? null : ((String) f.get("tipo_ref")).trim();
            OffsetDateTime vence = emision.toLocalDate().plusDays(sunat.plazoDias(tipo, tipoRef) + 1L)
                    .atStartOfDay(Fechas.ZONA).toOffsetDateTime();
            if (!vence.isAfter(ahora)) {
                vencidos.add(new PorVencer(id, numero, descripcion(tipo), emision, vence, estado));
            } else if (Duration.between(ahora, vence).compareTo(Duration.ofHours(24)) < 0) {
                vencen.add(new PorVencer(id, numero, descripcion(tipo), emision, vence, estado));
            }
            if (Comprobante.RECHAZADO.equals(estado) && !emision.isBefore(ahora.minusDays(7))) {
                rechazos.add(new Rechazo(id, numero, emision, (String) f.get("codigo_respuesta"),
                        (String) f.get("mensaje_respuesta")));
            }
        }
        return new EnviosSunatResponse(enCola, colaDesde, enDuda, sinFirmar, vencen, vencidos, rechazos,
                rechazadosSinResolver, proveedor.venceCertificado().orElse(null), proveedor.faltaCertificado(),
                faltanDatosEmpresa, causas.values().stream()
                        .sorted(Comparator.comparingLong(Causa::cantidad).reversed()).toList());
    }

    private static OffsetDateTime fecha(Object valor) {
        return valor instanceof OffsetDateTime f ? f : ((Timestamp) valor).toInstant().atOffset(ZoneOffset.UTC);
    }

    private static String descripcion(String tipo) {
        return switch (tipo) {
            case "01" -> "FACTURA";
            case "03" -> "BOLETA";
            default -> "NOTA_CREDITO";
        };
    }

    private static boolean puedeVer(Comprobante c, Sesion sesion) {
        return !"OPERADOR".equals(sesion.rol())
                || c.getVenta().getCaja().getOperador().getId().equals(sesion.usuarioId());
    }

    private SerieComprobante serieActiva(Short estacionId, String tipo, char letra, String descripcion) {
        return series.activa(estacionId, tipo, String.valueOf(letra))
                .orElseThrow(() -> new ReglaDeNegocioException(
                        "La estación no tiene una serie activa para " + descripcion));
    }
}

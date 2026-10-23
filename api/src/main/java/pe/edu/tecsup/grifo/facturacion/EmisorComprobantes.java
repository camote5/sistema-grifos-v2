package pe.edu.tecsup.grifo.facturacion;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.estacion.Empresa;
import pe.edu.tecsup.grifo.estacion.EmpresaRepository;
import pe.edu.tecsup.grifo.estacion.Estacion;
import pe.edu.tecsup.grifo.facturacion.DocumentoElectronico.Emisor;
import pe.edu.tecsup.grifo.facturacion.DocumentoElectronico.Linea;
import pe.edu.tecsup.grifo.facturacion.DocumentoElectronico.Referencia;
import pe.edu.tecsup.grifo.facturacion.ProveedorElectronico.Respuesta;
import pe.edu.tecsup.grifo.facturacion.ProveedorElectronico.Resultado;

/**
 * Envía los comprobantes al PSE (outbox, docs/v2/backend.md 4.4). Nunca dentro de la transacción
 * de la venta: la venta ya está guardada cuando se intenta el envío.
 *
 * Cada intento tiene tres pasos, cada uno en su propia transacción corta:
 * 1. Reclamar: bloquea la fila (SKIP LOCKED), la marca ENVIADO y fija cuándo reintentar si este
 *    proceso se cae. Dos procesos nunca toman el mismo comprobante.
 * 2. Enviar, fuera de toda transacción. Si ya estaba ENVIADO (un intento anterior pudo llegar al
 *    PSE), primero se consulta para no duplicarlo.
 * 3. Registrar la respuesta. Una nota de crédito aceptada anula el comprobante que referencia.
 */
@Service
public class EmisorComprobantes {

    private static final Logger LOG = LoggerFactory.getLogger(EmisorComprobantes.class);

    /** Espera antes del siguiente intento: 30 s, 1 min, 2 min… hasta 1 hora. */
    static Duration espera(int intento) {
        long segundos = 30L << Math.min(Math.max(intento - 1, 0), 7);
        return Duration.ofSeconds(Math.min(segundos, 3600));
    }

    private final ComprobanteRepository comprobantes;
    private final EmpresaRepository empresas;
    private final ProveedorElectronico proveedor;
    private final TransactionTemplate tx;
    private final ConfiguracionFacturacion config;

    public EmisorComprobantes(ComprobanteRepository comprobantes, EmpresaRepository empresas,
            ProveedorElectronico proveedor, PlatformTransactionManager transacciones, ConfiguracionFacturacion config) {
        this.comprobantes = comprobantes;
        this.empresas = empresas;
        this.proveedor = proveedor;
        this.tx = new TransactionTemplate(transacciones);
        this.config = config;
    }

    /** Intenta enviar un comprobante si está en cola y ya le toca. Si otro proceso lo tiene, no hace nada. */
    public void intentar(Long id) {
        Envio envio = tx.execute(estado -> reclamar(id));
        if (envio == null) {
            return;
        }
        Respuesta respuesta;
        try {
            respuesta = envio.documento() == null
                    ? Respuesta.errorTemporal("Faltan los datos de la empresa emisora (PUT /api/v1/empresa)")
                    : enviar(envio);
        } catch (RuntimeException error) {
            LOG.warn("Falló el envío del comprobante {}", id, error);
            respuesta = Respuesta.errorTemporal("Error al enviar: " + error.getMessage());
        }
        Respuesta definitiva = respuesta;
        tx.executeWithoutResult(estado -> registrar(id, definitiva));
    }

    /** Recorre la cola. Lo llama la tarea programada (ColaDeComprobantes). */
    public int procesarCola() {
        List<Long> pendientes = comprobantes.enColaParaIntentar(config.loteCola());
        pendientes.forEach(this::intentar);
        return pendientes.size();
    }

    private record Envio(boolean yaEnviadoAntes, DocumentoElectronico documento) {
    }

    private Envio reclamar(Long id) {
        OffsetDateTime ahora = Fechas.ahora();
        Comprobante comprobante = comprobantes.paraEnviar(id)
                .filter(c -> !c.getProximoIntento().isAfter(ahora))
                .orElse(null);
        if (comprobante == null) {
            return null;
        }
        boolean yaEnviado = Comprobante.ENVIADO.equals(comprobante.getEstado());
        comprobante.reclamar(ahora, espera(comprobante.getIntentos() + 1));
        return new Envio(yaEnviado, documento(comprobante));
    }

    private Respuesta enviar(Envio envio) {
        DocumentoElectronico doc = envio.documento();
        if (envio.yaEnviadoAntes()) {
            Respuesta consulta = proveedor.consultar(doc.tipo(), doc.serie(), doc.numero());
            if (consulta.resultado() != Resultado.NO_EXISTE) {
                return consulta;
            }
        }
        return proveedor.enviar(doc);
    }

    private void registrar(Long id, Respuesta respuesta) {
        Comprobante comprobante = comprobantes.paraActualizar(id).orElseThrow();
        comprobante.registrar(respuesta, Fechas.ahora());
        if (comprobante.esValidoAnteSunat() && comprobante.getReferencia() != null) {
            comprobante.getReferencia().anular();
        }
    }

    /** Arma el documento desde lo guardado. Sin datos de la empresa no se puede emitir. */
    private DocumentoElectronico documento(Comprobante c) {
        Empresa empresa = empresas.unica().orElse(null);
        if (empresa == null) {
            return null;
        }
        Estacion estacion = c.getSerieComprobante().getEstacion();
        Emisor emisor = new Emisor(empresa.getRuc(), empresa.getRazonSocial(), empresa.getNombreComercial(),
                empresa.getDireccionFiscal(), estacion.getCodigoSunat(), estacion.getDireccion());
        List<Linea> lineas = c.getVenta().getDetalles().stream().map(d -> {
            Montos.Desglose montos = Montos.desglosar(d.getImporte(), config.tasaIgv());
            String unidad = switch (d.getProducto().getUnidad()) {  // catálogo 03 de SUNAT
                case "M3" -> "MTQ";
                case "L" -> "LTR";
                default -> "GLL";
            };
            return new Linea(d.getProducto().getCodigo(), d.getProducto().getNombre(), unidad, d.getCantidad(),
                    Montos.sinIgv(d.getPrecioUnitario(), config.tasaIgv()), d.getPrecioUnitario(), montos.gravada(),
                    montos.igv(), montos.total());
        }).toList();
        Comprobante ref = c.getReferencia();
        Referencia referencia = ref == null ? null
                : new Referencia(ref.getTipo(), ref.getSerie(), ref.getNumero(), c.getMotivoCodigo(),
                        c.getMotivoDescripcion());
        return new DocumentoElectronico(emisor, c.getTipo(), c.getSerie(), c.getNumero(),
                Fechas.enPeru(c.getFechaEmision()), c.cliente(), "PEN", c.getGravada(), c.getIgv(), c.getTotal(),
                lineas, referencia);
    }
}

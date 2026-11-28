package pe.edu.tecsup.grifo.facturacion;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pe.edu.tecsup.grifo.aviso.EventosDeOperacion;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.estacion.Empresa;
import pe.edu.tecsup.grifo.estacion.EmpresaRepository;
import pe.edu.tecsup.grifo.estacion.Estacion;
import pe.edu.tecsup.grifo.facturacion.DocumentoElectronico.Emisor;
import pe.edu.tecsup.grifo.facturacion.DocumentoElectronico.Linea;
import pe.edu.tecsup.grifo.facturacion.DocumentoElectronico.Referencia;
import pe.edu.tecsup.grifo.facturacion.ProveedorElectronico.Firmado;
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

    /** Nunca menos que lo que puede durar un intento (más un margen): así la cola no lo reclama a mitad. */
    static Duration espera(int intento, Duration tiempoMaximo) {
        Duration minima = tiempoMaximo.isZero() ? Duration.ZERO : tiempoMaximo.plusSeconds(15);
        Duration base = espera(intento);
        return base.compareTo(minima) >= 0 ? base : minima;
    }

    private final ComprobanteRepository comprobantes;
    private final EmpresaRepository empresas;
    private final ProveedorElectronico proveedor;
    private final TransactionTemplate tx;
    private final ConfiguracionFacturacion config;
    private final ArchivoComprobanteRepository archivos;
    private final TaskExecutor segundoPlano;
    private final ApplicationEventPublisher eventos;

    public EmisorComprobantes(ComprobanteRepository comprobantes, EmpresaRepository empresas,
            ProveedorElectronico proveedor, PlatformTransactionManager transacciones, ConfiguracionFacturacion config,
            ArchivoComprobanteRepository archivos, @Qualifier("applicationTaskExecutor") TaskExecutor segundoPlano,
            ApplicationEventPublisher eventos) {
        this.comprobantes = comprobantes;
        this.empresas = empresas;
        this.proveedor = proveedor;
        this.tx = new TransactionTemplate(transacciones);
        this.config = config;
        this.archivos = archivos;
        this.segundoPlano = segundoPlano;
        this.eventos = eventos;
    }

    /**
     * Tras guardar la venta o la nota. Con un proveedor que firma en GRIFO (SUNAT directo), firma ahora
     * (el ticket sale con el hash y el QR reales) y envía en segundo plano: la venta nunca espera a SUNAT
     * ni falla por la firma; si algo falla, la cola reintenta. Con el simulador, envía aquí mismo.
     */
    public void programar(Long id) {
        if (!proveedor.firmaLocal()) {
            intentar(id);
            return;
        }
        try {
            // Primero se bloquea la fila: la cola (SKIP LOCKED) la salta mientras se firma, o se espera a
            // que la cola termine y se encuentra el archivo que ya firmó. Sin esto chocan (interbloqueo,
            // clave duplicada o el estado pisado de vuelta a PENDIENTE).
            tx.executeWithoutResult(estado -> {
                comprobantes.paraActualizar(id).orElseThrow();
                firmarSiFalta(id);
            });
        } catch (RuntimeException error) {
            LOG.warn("No se pudo firmar el comprobante {}: {}", id, error.getMessage());
        }
        segundoPlano.execute(() -> intentar(id));
    }

    /** Firma una sola vez: el XML guardado es el que se envía en cada intento. Devuelve el archivo. */
    private ArchivoComprobante firmarSiFalta(Long id) {
        return archivos.findById(id).orElseGet(() -> {
            Comprobante comprobante = comprobantes.findById(id).orElseThrow();
            DocumentoElectronico documento = documento(comprobante);
            if (documento == null) {
                throw new IllegalStateException("Faltan los datos de la empresa emisora (PUT /api/v1/empresa)");
            }
            Firmado firmado = proveedor.firmar(documento);
            comprobante.firmado(firmado.hash(), firmado.qr());
            return archivos.save(ArchivoComprobante.de(id, firmado, Fechas.ahora()));
        });
    }

    /** Intenta enviar un comprobante si está en cola y ya le toca. Si otro proceso lo tiene, no hace nada. */
    public void intentar(Long id) {
        if (!proveedor.disponible()) {
            return;   // cortacircuito abierto: no se reclama, así no suma un intento sin haberse enviado (4.25)
        }
        Envio envio = tx.execute(estado -> reclamar(id));
        if (envio == null) {
            return;
        }
        Respuesta respuesta;
        try {
            respuesta = envio.documento() == null
                    ? Respuesta.errorTemporal("Faltan los datos de la empresa emisora (PUT /api/v1/empresa)")
                    : envio.sinFirma() != null ? Respuesta.errorTemporal(envio.sinFirma()) : enviar(envio);
        } catch (RuntimeException error) {
            LOG.warn("Falló el envío del comprobante {}", id, error);
            respuesta = Respuesta.errorTemporal("Error al enviar: " + error.getMessage());
        }
        Respuesta definitiva = respuesta;
        tx.executeWithoutResult(estado -> registrar(id, definitiva, envio.estadoAntes()));
    }

    /** Recorre la cola. Lo llama la tarea programada (ColaDeComprobantes). */
    public int procesarCola() {
        if (!proveedor.disponible()) {
            return 0;
        }
        List<Long> pendientes = comprobantes.enColaParaIntentar(config.loteCola());
        pendientes.forEach(this::intentar);
        return pendientes.size();
    }

    /**
     * firmado: el XML guardado (solo si el proveedor firma en GRIFO); sinFirma: por qué no se pudo firmar;
     * estadoAntes: el estado antes de reclamarlo, para avisar solo si el intento lo cambia.
     */
    private record Envio(boolean yaEnviadoAntes, boolean enDuda, DocumentoElectronico documento, Firmado firmado,
            String sinFirma, String estadoAntes) {
    }

    private Envio reclamar(Long id) {
        OffsetDateTime ahora = Fechas.ahora();
        Comprobante comprobante = comprobantes.paraEnviar(id)
                .filter(c -> !c.getProximoIntento().isAfter(ahora))
                .orElse(null);
        if (comprobante == null) {
            return null;
        }
        String estadoAntes = comprobante.getEstado();
        boolean yaEnviado = Comprobante.ENVIADO.equals(estadoAntes);
        comprobante.reclamar(ahora, espera(comprobante.getIntentos() + 1, proveedor.tiempoMaximo()));
        DocumentoElectronico documento = documento(comprobante);
        Firmado firmado = null;
        String sinFirma = null;
        if (proveedor.firmaLocal() && documento != null) {
            try {
                ArchivoComprobante archivo = firmarSiFalta(id);
                firmado = new Firmado(archivo.getNombre(), archivo.getXml(), comprobante.getHash(), comprobante.getQr());
            } catch (RuntimeException error) {
                sinFirma = "No se pudo firmar: " + error.getMessage();
            }
        }
        return new Envio(yaEnviado, comprobante.enDuda(), documento, firmado, sinFirma,
                estadoAntes);
    }

    /**
     * Si ya se envió antes, primero se consulta para no duplicarlo. Un comprobante en duda (SUNAT dice
     * que ya lo tiene) solo se resuelve consultando: sin servicio de consulta, espera y no se reenvía.
     */
    private Respuesta enviar(Envio envio) {
        DocumentoElectronico doc = envio.documento();
        if (envio.yaEnviadoAntes()) {
            Respuesta consulta = proveedor.consultar(doc.tipo(), doc.serie(), doc.numero());
            if (consulta.resultado() == Resultado.NO_DISPONIBLE && envio.enDuda()) {
                return Respuesta.enDuda(null, "En duda ante SUNAT: no hay servicio de consulta para confirmarlo");
            }
            if (consulta.resultado() != Resultado.NO_EXISTE && consulta.resultado() != Resultado.NO_DISPONIBLE) {
                return consulta;
            }
        }
        Respuesta respuesta = envio.firmado() != null ? proveedor.enviarFirmado(doc, envio.firmado())
                : proveedor.enviar(doc);
        if (respuesta.resultado() == Resultado.EN_DUDA) {
            Respuesta consulta = proveedor.consultar(doc.tipo(), doc.serie(), doc.numero());
            if (consulta.resultado() == Resultado.ACEPTADO || consulta.resultado() == Resultado.OBSERVADO
                    || consulta.resultado() == Resultado.RECHAZADO) {
                return consulta;
            }
        }
        return respuesta;
    }

    /**
     * Guarda la respuesta. El aviso en vivo sale solo si el estado cambió respecto del que tenía antes de
     * este intento: un reintento que sigue ENVIADO (error temporal o en duda) no avisa otra vez.
     */
    private void registrar(Long id, Respuesta respuesta, String estadoAntes) {
        Comprobante comprobante = comprobantes.paraActualizar(id).orElseThrow();
        OffsetDateTime ahora = Fechas.ahora();
        if (respuesta.hash() == null && comprobante.getHash() != null) {
            // La consulta a SUNAT no trae el hash: se conserva el de la firma (el del ticket).
            respuesta = new Respuesta(respuesta.resultado(), respuesta.codigo(), respuesta.mensaje(),
                    comprobante.getHash(), comprobante.getQr(), respuesta.enlacePdf(), respuesta.enlaceXml(),
                    respuesta.enlaceCdr(), respuesta.cdr());
        }
        ArchivoComprobante archivo = archivos.findById(id).orElse(null);
        if (archivo != null) {
            if (respuesta.cdr() != null) {
                archivo.guardarCdr(respuesta.cdr(), ahora);
            }
            // Los archivos se descargan de la API (GET /comprobantes/{id}/xml y /cdr), no del proveedor.
            String base = "/api/v1/comprobantes/" + id;
            respuesta = new Respuesta(respuesta.resultado(), respuesta.codigo(), respuesta.mensaje(), respuesta.hash(),
                    respuesta.qr(), respuesta.enlacePdf(), base + "/xml",
                    archivo.getCdr() != null ? base + "/cdr" : null, respuesta.cdr());
        }
        comprobante.registrar(respuesta, ahora);
        if (comprobante.esValidoAnteSunat() && comprobante.getReferencia() != null) {
            comprobante.getReferencia().anular();
        }
        if (comprobante.getEstado().equals(estadoAntes)) {
            return;
        }
        // Dentro de la transacción corta de registrar: el aviso sale al confirmarse el nuevo estado.
        eventos.publishEvent(new EventosDeOperacion.ComprobanteActualizado(comprobante.getId(),
                comprobante.getVenta().getId(), comprobante.getSerieComprobante().getEstacion().getId(),
                comprobante.getEstado()));
    }

    /** Una factura con parte a crédito: una cuota por esa parte, al día 1 del mes siguiente (hora de Lima). */
    private static DocumentoElectronico.FormaPago formaPago(Comprobante c) {
        BigDecimal aCredito = c.getVenta().montoACredito();
        if (!"01".equals(c.getTipo()) || aCredito.signum() <= 0) {
            return null;
        }
        LocalDate vence = c.getFechaEmision().atZoneSameInstant(Fechas.ZONA).toLocalDate()
                .withDayOfMonth(1).plusMonths(1);
        return new DocumentoElectronico.FormaPago(aCredito.setScale(2), vence);
    }

    /** Arma el documento desde lo guardado. Sin datos de la empresa no se puede emitir. */
    private DocumentoElectronico documento(Comprobante c) {
        Empresa empresa = empresas.unica().orElse(null);
        if (empresa == null) {
            return null;
        }
        Estacion estacion = c.getSerieComprobante().getEstacion();
        Emisor emisor = new Emisor(empresa.getRuc(), empresa.getRazonSocial(), empresa.getNombreComercial(),
                empresa.getDireccionFiscal(), estacion.getCodigoSunat(), estacion.getDireccion(), empresa.getUbigeo());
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
                lineas, referencia, config.tasaIgv(), formaPago(c));
    }
}

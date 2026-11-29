package pe.edu.tecsup.grifo.facturacion;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import pe.edu.tecsup.grifo.venta.Venta;

/**
 * Comprobante electrónico (docs/v2/backend.md 4.3 a 4.5). Su contenido no cambia después de
 * crearse: el emisor solo registra el avance del envío (estado, intentos, respuesta, hash, QR).
 */
@Entity
@Table(name = "comprobante")
public class Comprobante {

    public static final String PENDIENTE = "PENDIENTE";
    public static final String ENVIADO = "ENVIADO";
    public static final String ACEPTADO = "ACEPTADO";
    public static final String OBSERVADO = "OBSERVADO";
    public static final String RECHAZADO = "RECHAZADO";
    public static final String ANULADO = "ANULADO";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "venta_id", nullable = false)
    private Venta venta;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "serie_id", nullable = false)
    private SerieComprobante serieComprobante;

    @Column(nullable = false, length = 2)
    private String tipo;

    @Column(nullable = false, length = 4)
    private String serie;

    @Column(nullable = false)
    private Integer numero;

    @Column(name = "fecha_emision", nullable = false)
    private OffsetDateTime fechaEmision;

    @Column(name = "cliente_tipo_doc", nullable = false, length = 1)
    private String clienteTipoDoc;

    @Column(name = "cliente_num_doc", length = 15)
    private String clienteNumDoc;

    @Column(name = "cliente_nombre", length = 150)
    private String clienteNombre;

    @Column(name = "cliente_direccion", length = 200)
    private String clienteDireccion;

    @Column(name = "cliente_verificacion", length = 10)
    private String clienteVerificacion;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal gravada;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal igv;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal total;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "comprobante_ref_id")
    private Comprobante referencia;

    @Column(name = "motivo_codigo", length = 2)
    private String motivoCodigo;

    @Column(name = "motivo_descripcion", length = 200)
    private String motivoDescripcion;

    @Column(nullable = false, length = 10)
    private String estado = PENDIENTE;

    @Column(nullable = false)
    private Short intentos = 0;

    @Column(name = "proximo_intento", nullable = false)
    private OffsetDateTime proximoIntento;

    @Column(name = "enviado_en")
    private OffsetDateTime enviadoEn;

    @Column(name = "respondido_en")
    private OffsetDateTime respondidoEn;

    @Column(name = "codigo_respuesta", length = 10)
    private String codigoRespuesta;

    @Column(name = "mensaje_respuesta")
    private String mensajeRespuesta;

    @Column(length = 100)
    private String hash;

    private String qr;

    @Column(name = "enlace_pdf")
    private String enlacePdf;

    @Column(name = "enlace_xml")
    private String enlaceXml;

    @Column(name = "enlace_cdr")
    private String enlaceCdr;

    @Column(name = "creado_por", nullable = false)
    private Integer creadoPor;

    @Column(name = "en_duda_desde")
    private OffsetDateTime enDudaDesde;

    /** Por qué no se entregó en el último intento; nula si aún no se intentó o ya hubo respuesta definitiva. */
    @Enumerated(EnumType.STRING)
    @Column(name = "causa_espera")
    private CausaDeEspera causaEspera;

    protected Comprobante() {
    }

    /** Comprobante nuevo, pendiente de envío desde ya. */
    Comprobante(Venta venta, SerieComprobante serie, int numero, OffsetDateTime fechaEmision,
            DatosCliente cliente, BigDecimal gravada, BigDecimal igv, BigDecimal total, Comprobante referencia,
            String motivoCodigo, String motivoDescripcion, Integer creadoPor) {
        this.venta = venta;
        this.serieComprobante = serie;
        this.tipo = serie.getTipo();
        this.serie = serie.getSerie();
        this.numero = numero;
        this.fechaEmision = fechaEmision;
        this.clienteTipoDoc = cliente.tipo().codigoSunat();
        this.clienteNumDoc = cliente.numero();
        this.clienteNombre = cliente.nombre();
        this.clienteDireccion = cliente.direccion();
        this.clienteVerificacion = cliente.verificacion();
        this.gravada = gravada;
        this.igv = igv;
        this.total = total;
        this.referencia = referencia;
        this.motivoCodigo = motivoCodigo;
        this.motivoDescripcion = motivoDescripcion;
        this.proximoIntento = fechaEmision;
        this.creadoPor = creadoPor;
    }

    // ---------- avance del envío (solo el emisor) ----------

    /** El emisor lo toma para enviarlo; si el proceso se cae, se reintenta cuando pase la espera. */
    void reclamar(OffsetDateTime ahora, Duration espera) {
        this.estado = ENVIADO;
        this.intentos = (short) (intentos + 1);
        this.enviadoEn = ahora;
        this.proximoIntento = ahora.plus(espera);
    }

    /** Registra lo que respondió el proveedor. Un error temporal deja el comprobante en cola. */
    void registrar(ProveedorElectronico.Respuesta respuesta, OffsetDateTime ahora) {
        this.codigoRespuesta = respuesta.codigo();
        this.mensajeRespuesta = respuesta.mensaje();
        switch (respuesta.resultado()) {
            case ACEPTADO, OBSERVADO -> {
                this.estado = respuesta.resultado() == ProveedorElectronico.Resultado.ACEPTADO ? ACEPTADO : OBSERVADO;
                this.hash = respuesta.hash();
                this.qr = respuesta.qr();
                this.enlacePdf = respuesta.enlacePdf();
                this.enlaceXml = respuesta.enlaceXml();
                this.enlaceCdr = respuesta.enlaceCdr();
                this.respondidoEn = ahora;
                this.enDudaDesde = null;
                this.causaEspera = null;
            }
            case RECHAZADO -> {
                this.estado = RECHAZADO;
                this.enlaceXml = respuesta.enlaceXml();
                this.enlaceCdr = respuesta.enlaceCdr();
                this.respondidoEn = ahora;
                this.enDudaDesde = null;
                this.causaEspera = null;
            }
            case EN_DUDA -> {
                // Sigue ENVIADO: en cola y vigente para su venta; la consulta a SUNAT lo resuelve.
                this.enDudaDesde = enDudaDesde != null ? enDudaDesde : ahora;
                this.causaEspera = CausaDeEspera.EN_DUDA;
            }
            default -> {
                // ERROR_TEMPORAL o NO_EXISTE: sigue en cola; proximoIntento ya quedó al reclamarlo.
                this.causaEspera = respuesta.resultado() == ProveedorElectronico.Resultado.ERROR_TEMPORAL
                        ? (respuesta.causa() != null ? respuesta.causa() : CausaDeEspera.OTRA) : causaEspera;
            }
        }
    }

    /** Firmado en GRIFO al vender: el ticket ya lleva el hash y el QR reales, antes de enviarlo. */
    void firmado(String hash, String qr) {
        this.hash = hash;
        this.qr = qr;
    }

    /** Lo anula una nota de crédito aceptada. */
    void anular() {
        this.estado = ANULADO;
    }

    /** El administrador pide reintentar ahora sin esperar la siguiente vuelta de la cola. */
    void reintentarDesde(OffsetDateTime ahora) {
        this.proximoIntento = ahora;
    }

    public boolean enCola() {
        return PENDIENTE.equals(estado) || ENVIADO.equals(estado);
    }

    /** Lo que aparece impreso: B001-00000123. */
    public String numeroCompleto() {
        return serie + "-" + String.format("%08d", numero);
    }

    /** No se sabe si SUNAT lo recibió (docs/v2/backend.md 4.4). */
    public boolean enDuda() {
        return enDudaDesde != null;
    }

    public CausaDeEspera getCausaEspera() {
        return causaEspera;
    }

    public OffsetDateTime getEnDudaDesde() {
        return enDudaDesde;
    }

    public boolean esValidoAnteSunat() {
        return ACEPTADO.equals(estado) || OBSERVADO.equals(estado);
    }

    public DatosCliente cliente() {
        return new DatosCliente(DocumentoCliente.deCodigoSunat(clienteTipoDoc), clienteNumDoc, clienteNombre,
                clienteDireccion, clienteVerificacion);
    }

    public Long getId() {
        return id;
    }

    public Venta getVenta() {
        return venta;
    }

    public SerieComprobante getSerieComprobante() {
        return serieComprobante;
    }

    public String getTipo() {
        return tipo;
    }

    public String getSerie() {
        return serie;
    }

    public Integer getNumero() {
        return numero;
    }

    public OffsetDateTime getFechaEmision() {
        return fechaEmision;
    }

    public BigDecimal getGravada() {
        return gravada;
    }

    public BigDecimal getIgv() {
        return igv;
    }

    public BigDecimal getTotal() {
        return total;
    }

    public Comprobante getReferencia() {
        return referencia;
    }

    public String getMotivoCodigo() {
        return motivoCodigo;
    }

    public String getMotivoDescripcion() {
        return motivoDescripcion;
    }

    public String getEstado() {
        return estado;
    }

    public Short getIntentos() {
        return intentos;
    }

    public OffsetDateTime getProximoIntento() {
        return proximoIntento;
    }

    public OffsetDateTime getEnviadoEn() {
        return enviadoEn;
    }

    public OffsetDateTime getRespondidoEn() {
        return respondidoEn;
    }

    public String getCodigoRespuesta() {
        return codigoRespuesta;
    }

    public String getMensajeRespuesta() {
        return mensajeRespuesta;
    }

    public String getHash() {
        return hash;
    }

    public String getQr() {
        return qr;
    }

    public String getEnlacePdf() {
        return enlacePdf;
    }

    public String getEnlaceXml() {
        return enlaceXml;
    }

    public String getEnlaceCdr() {
        return enlaceCdr;
    }

    public Integer getCreadoPor() {
        return creadoPor;
    }
}

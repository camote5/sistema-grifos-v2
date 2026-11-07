package pe.edu.tecsup.grifo.credito;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

/** Un documento firmado de un pago o de una devolución. No se borra. */
@Entity
@Table(name = "documento_adjunto")
public class DocumentoAdjunto {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pago_id")
    private PagoCliente pago;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "devolucion_id")
    private DevolucionCredito devolucion;

    @Column(nullable = false, length = 150)
    private String nombre;

    @Column(name = "tipo_contenido", nullable = false, length = 30)
    private String tipoContenido;

    @Column(nullable = false)
    private byte[] contenido;

    @Column(name = "subido_por", nullable = false)
    private Integer subidoPor;

    @Column(name = "subido_en", nullable = false)
    private OffsetDateTime subidoEn;

    protected DocumentoAdjunto() {
    }

    public DocumentoAdjunto(PagoCliente pago, DevolucionCredito devolucion, String nombre, String tipoContenido,
            byte[] contenido, Integer subidoPor, OffsetDateTime subidoEn) {
        this.pago = pago;
        this.devolucion = devolucion;
        this.nombre = nombre;
        this.tipoContenido = tipoContenido;
        this.contenido = contenido;
        this.subidoPor = subidoPor;
        this.subidoEn = subidoEn;
    }

    public Integer getId() {
        return id;
    }

    public PagoCliente getPago() {
        return pago;
    }

    public DevolucionCredito getDevolucion() {
        return devolucion;
    }

    public String getNombre() {
        return nombre;
    }

    public String getTipoContenido() {
        return tipoContenido;
    }

    public byte[] getContenido() {
        return contenido;
    }

    public OffsetDateTime getSubidoEn() {
        return subidoEn;
    }
}

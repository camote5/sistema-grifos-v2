package pe.edu.tecsup.grifo.facturacion;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

/**
 * El XML firmado de un comprobante y el CDR de SUNAT (V18). El XML se guarda una sola vez, al
 * firmar, y es exactamente el que se envía en cada intento: nunca se vuelve a generar.
 */
@Entity
@Table(name = "comprobante_archivo")
public class ArchivoComprobante {

    @Id
    @Column(name = "comprobante_id")
    private Long comprobanteId;

    @Column(nullable = false, length = 60)
    private String nombre;

    @Column(nullable = false)
    private byte[] xml;

    @Column(name = "firmado_en", nullable = false)
    private OffsetDateTime firmadoEn;

    private byte[] cdr;

    @Column(name = "cdr_en")
    private OffsetDateTime cdrEn;

    protected ArchivoComprobante() {
    }

    public static ArchivoComprobante de(Long comprobanteId, ProveedorElectronico.Firmado firmado,
            OffsetDateTime ahora) {
        ArchivoComprobante archivo = new ArchivoComprobante();
        archivo.comprobanteId = comprobanteId;
        archivo.nombre = firmado.nombre();
        archivo.xml = firmado.xml();
        archivo.firmadoEn = ahora;
        return archivo;
    }

    public void guardarCdr(byte[] cdr, OffsetDateTime ahora) {
        this.cdr = cdr;
        this.cdrEn = ahora;
    }

    public Long getComprobanteId() {
        return comprobanteId;
    }

    public String getNombre() {
        return nombre;
    }

    public byte[] getXml() {
        return xml;
    }

    public byte[] getCdr() {
        return cdr;
    }
}

package pe.edu.tecsup.grifo.precios.precio;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

@Entity
@Table(name = "lista_petroperu")
public class ListaPetroperu {

    public static final String LEIDA = "LEIDA";
    public static final String ILEGIBLE = "ILEGIBLE";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String numero;

    @Column(nullable = false)
    private String url;

    @Column(name = "vigente_desde")
    private OffsetDateTime vigenteDesde;

    @Column(nullable = false)
    private String huella;

    @Column(nullable = false)
    private String estado;

    @Column(name = "leida_en", nullable = false)
    private OffsetDateTime leidaEn;

    /** Desde cuándo está ilegible (leidaEn cambia con cada reintento): para saber si necesita atención. */
    @Column(name = "ilegible_desde")
    private OffsetDateTime ilegibleDesde;

    protected ListaPetroperu() {
    }

    public ListaPetroperu(String numero, String url, OffsetDateTime vigenteDesde, String huella, String estado,
            OffsetDateTime leidaEn) {
        this.numero = numero;
        this.url = url;
        this.vigenteDesde = vigenteDesde;
        this.huella = huella;
        this.estado = estado;
        this.leidaEn = leidaEn;
        this.ilegibleDesde = ILEGIBLE.equals(estado) ? leidaEn : null;
    }

    /** Una lista que estaba ILEGIBLE se pudo leer (el PDF se corrigió o el lector mejoró). */
    public void marcarLeida(String numero, OffsetDateTime vigenteDesde, String huella, OffsetDateTime leidaEn) {
        this.numero = numero;
        this.vigenteDesde = vigenteDesde;
        this.huella = huella;
        this.estado = LEIDA;
        this.leidaEn = leidaEn;
        this.ilegibleDesde = null;
    }

    /** El mismo PDF (misma huella) ahora se encontró en otra dirección: la fila ilegible pasa a esa dirección. */
    public void usarUrl(String url) {
        this.url = url;
    }

    /** Se volvió a intentar y sigue ilegible. */
    public void sigueIlegible(String huella, OffsetDateTime leidaEn) {
        this.huella = huella;
        this.leidaEn = leidaEn;
    }

    public OffsetDateTime getIlegibleDesde() {
        return ilegibleDesde;
    }

    public Long getId() {
        return id;
    }

    public String getNumero() {
        return numero;
    }

    public String getUrl() {
        return url;
    }

    public OffsetDateTime getVigenteDesde() {
        return vigenteDesde;
    }

    public String getHuella() {
        return huella;
    }

    public String getEstado() {
        return estado;
    }

    public OffsetDateTime getLeidaEn() {
        return leidaEn;
    }
}

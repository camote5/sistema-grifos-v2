package pe.edu.tecsup.grifo.central.sede;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import org.hibernate.annotations.DynamicUpdate;

/** Una sede de la empresa: una celda con su propia API y su propia base. El centro guarda quién es y cómo está. */
/**
 * DynamicUpdate: cada guardado escribe solo las columnas que cambió, para que el latido, un lote y una orden del dueño
 * que coincidan no se pisen entre sí.
 */
@Entity
@DynamicUpdate
@Table(name = "sede")
public class Sede {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Short id;

    @Column(nullable = false, unique = true, length = 10)
    private String codigo;

    @Column(nullable = false, length = 120)
    private String nombre;

    @Column(length = 200)
    private String direccion;

    @Column(columnDefinition = "bpchar", length = 4)
    private String anexo;

    @Column(name = "numero_serie", nullable = false, unique = true)
    private short numeroSerie;

    @Column(name = "url_publica", length = 200)
    private String urlPublica;

    @Column(name = "clave_hash", nullable = false, columnDefinition = "bpchar", length = 64)
    private String claveHash;

    @Column(nullable = false)
    private boolean activa = true;

    @Column(nullable = false)
    private boolean bloqueada;

    @Column(name = "bloqueo_motivo", length = 200)
    private String bloqueoMotivo;

    @Column(name = "ultimo_latido")
    private OffsetDateTime ultimoLatido;

    @Column(name = "version_api", length = 60)
    private String versionApi;

    @Column(name = "ultima_venta_en")
    private OffsetDateTime ultimaVentaEn;

    @Column(name = "pendientes_de_envio")
    private Integer pendientesDeEnvio;

    @Column(name = "bloqueada_informada")
    private Boolean bloqueadaInformada;

    @Column(name = "numero_serie_informado")
    private Short numeroSerieInformado;

    @Column(name = "creada_en", insertable = false, updatable = false)
    private OffsetDateTime creadaEn;

    @Column(name = "ultimo_lote")
    private Long ultimoLote;

    @Column(name = "ultimo_lote_en")
    private OffsetDateTime ultimoLoteEn;

    @Column(name = "filas_recibidas", nullable = false)
    private long filasRecibidas;

    protected Sede() {
    }

    /** Llegó un lote de eventos de la celda. */
    public void sincronizo(Long lote, OffsetDateTime ahora, int filas) {
        this.ultimoLote = lote;
        this.ultimoLoteEn = ahora;
        this.filasRecibidas += filas;
    }

    /** null en una sede recién registrada, hasta que se vuelve a leer de la base. */
    public OffsetDateTime getCreadaEn() {
        return creadaEn;
    }

    public Long getUltimoLote() {
        return ultimoLote;
    }

    public OffsetDateTime getUltimoLoteEn() {
        return ultimoLoteEn;
    }

    public long getFilasRecibidas() {
        return filasRecibidas;
    }

    public Sede(String codigo, String nombre, short numeroSerie, String claveHash) {
        this.codigo = codigo;
        this.nombre = nombre;
        this.numeroSerie = numeroSerie;
        this.claveHash = claveHash;
    }

    /** Lo que venga en null no se cambia. */
    public void corregir(String nombre, String direccion, String anexo, String urlPublica, Boolean activa) {
        if (nombre != null) {
            this.nombre = nombre;
        }
        if (direccion != null) {
            this.direccion = direccion;
        }
        if (anexo != null) {
            this.anexo = anexo;
        }
        if (urlPublica != null) {
            this.urlPublica = urlPublica;
        }
        if (activa != null) {
            this.activa = activa;
        }
    }

    public void datos(String direccion, String anexo, String urlPublica) {
        this.direccion = direccion;
        this.anexo = anexo;
        this.urlPublica = urlPublica;
    }

    public void nuevaClave(String hash) {
        this.claveHash = hash;
    }

    public void pedirBloqueo(boolean bloquear, String motivo) {
        this.bloqueada = bloquear;
        this.bloqueoMotivo = bloquear ? motivo : null;
    }

    /** Lo que la celda dijo de sí misma en su latido. */
    public void latio(OffsetDateTime ahora, String versionApi, OffsetDateTime ultimaVentaEn, Integer pendientesDeEnvio,
            Boolean bloqueada, Short numeroSerie) {
        this.ultimoLatido = ahora;
        this.versionApi = versionApi;
        this.ultimaVentaEn = ultimaVentaEn;
        this.pendientesDeEnvio = pendientesDeEnvio;
        this.bloqueadaInformada = bloqueada;
        this.numeroSerieInformado = numeroSerie;
    }

    public Short getId() {
        return id;
    }

    public String getCodigo() {
        return codigo;
    }

    public String getNombre() {
        return nombre;
    }

    public String getDireccion() {
        return direccion;
    }

    public String getAnexo() {
        return anexo;
    }

    public short getNumeroSerie() {
        return numeroSerie;
    }

    public String getUrlPublica() {
        return urlPublica;
    }

    public String getClaveHash() {
        return claveHash;
    }

    public boolean isActiva() {
        return activa;
    }

    public boolean isBloqueada() {
        return bloqueada;
    }

    public String getBloqueoMotivo() {
        return bloqueoMotivo;
    }

    public OffsetDateTime getUltimoLatido() {
        return ultimoLatido;
    }

    public String getVersionApi() {
        return versionApi;
    }

    public OffsetDateTime getUltimaVentaEn() {
        return ultimaVentaEn;
    }

    public Integer getPendientesDeEnvio() {
        return pendientesDeEnvio;
    }

    public Boolean getBloqueadaInformada() {
        return bloqueadaInformada;
    }

    public Short getNumeroSerieInformado() {
        return numeroSerieInformado;
    }
}

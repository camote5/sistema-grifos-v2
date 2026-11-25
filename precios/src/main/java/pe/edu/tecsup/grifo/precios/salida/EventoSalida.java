package pe.edu.tecsup.grifo.precios.salida;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Bandeja de salida: un evento por precio publicado, en la misma transacción que la publicación. */
@Entity
@Table(name = "evento_salida")
public class EventoSalida {

    public static final String PRECIO_PUBLICADO = "PRECIO_PUBLICADO";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private long version;

    @Column(nullable = false)
    private String tipo;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private String datos;

    @Column(name = "creado_en", nullable = false)
    private OffsetDateTime creadoEn;

    @Column(name = "enviado_en")
    private OffsetDateTime enviadoEn;

    @Column(nullable = false)
    private int intentos;

    @Column(name = "proximo_intento")
    private OffsetDateTime proximoIntento;

    protected EventoSalida() {
    }

    public EventoSalida(long version, String tipo, String datos, OffsetDateTime creadoEn) {
        this.version = version;
        this.tipo = tipo;
        this.datos = datos;
        this.creadoEn = creadoEn;
    }

    /** La API no recibió el aviso: un intento más, y no se reintenta hasta {@code espera} segundos después. */
    public void fallo(long espera, OffsetDateTime ahora) {
        this.intentos++;
        this.proximoIntento = ahora.plusSeconds(espera);
    }

    public Long getId() {
        return id;
    }

    public long getVersion() {
        return version;
    }

    public String getTipo() {
        return tipo;
    }

    public String getDatos() {
        return datos;
    }

    public OffsetDateTime getCreadoEn() {
        return creadoEn;
    }

    public OffsetDateTime getEnviadoEn() {
        return enviadoEn;
    }

    public OffsetDateTime getProximoIntento() {
        return proximoIntento;
    }

    public int getIntentos() {
        return intentos;
    }
}

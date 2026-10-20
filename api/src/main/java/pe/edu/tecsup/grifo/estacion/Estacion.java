package pe.edu.tecsup.grifo.estacion;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;

/**
 * Estación de servicio de la empresa (v2). Ante SUNAT es un establecimiento: codigoSunat es su
 * código de anexo ("0000" el domicilio fiscal). Islas, tanques, terminales, series de
 * comprobantes y cajas pertenecen a una estación.
 */
@Entity
@Table(name = "estacion")
public class Estacion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Short id;

    @Column(nullable = false, unique = true, length = 10)
    private String codigo;

    @Column(nullable = false, length = 80)
    private String nombre;

    @Column(nullable = false, length = 200)
    private String direccion;

    @Column(name = "codigo_sunat", nullable = false, unique = true, length = 4)
    private String codigoSunat;

    @Column(nullable = false)
    private boolean activo = true;

    @Column(nullable = false)
    private boolean bloqueada;

    @Column(name = "bloqueo_motivo", length = 200)
    private String bloqueoMotivo;

    @Column(name = "bloqueada_en")
    private OffsetDateTime bloqueadaEn;

    @Column(name = "bloqueada_por")
    private Integer bloqueadaPor;

    protected Estacion() {
    }

    public Estacion(String codigo, String nombre, String direccion, String codigoSunat) {
        this.codigo = codigo;
        this.nombre = nombre;
        this.direccion = direccion;
        this.codigoSunat = codigoSunat;
    }

    public void actualizar(String nombre, String direccion, boolean activo) {
        this.nombre = nombre;
        this.direccion = direccion;
        this.activo = activo;
    }

    /** Bloqueo remoto de emergencia: mientras dure, la estación no vende ni abre cajas. */
    public void bloquear(String motivo, Integer usuarioId, OffsetDateTime ahora) {
        this.bloqueada = true;
        this.bloqueoMotivo = motivo;
        this.bloqueadaEn = ahora;
        this.bloqueadaPor = usuarioId;
    }

    public void desbloquear() {
        this.bloqueada = false;
        this.bloqueoMotivo = null;
        this.bloqueadaEn = null;
        this.bloqueadaPor = null;
    }

    public void verificarQueNoEsteBloqueada() {
        if (bloqueada) {
            throw new ReglaDeNegocioException("La estación " + codigo + " está bloqueada: " + bloqueoMotivo);
        }
    }

    public boolean estaBloqueada() {
        return bloqueada;
    }

    public String getBloqueoMotivo() {
        return bloqueoMotivo;
    }

    public OffsetDateTime getBloqueadaEn() {
        return bloqueadaEn;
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

    public String getCodigoSunat() {
        return codigoSunat;
    }

    public boolean estaActiva() {
        return activo;
    }
}

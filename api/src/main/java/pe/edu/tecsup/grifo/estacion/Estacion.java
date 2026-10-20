package pe.edu.tecsup.grifo.estacion;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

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

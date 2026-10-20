package pe.edu.tecsup.grifo.estacion;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** La empresa dueña de las estaciones: una sola fila (id = 1). Es el emisor de los comprobantes. */
@Entity
@Table(name = "empresa")
public class Empresa {

    static final short ID = 1;

    @Id
    private Short id = ID;

    @Column(nullable = false, length = 11)
    private String ruc;

    @Column(name = "razon_social", nullable = false, length = 150)
    private String razonSocial;

    @Column(name = "nombre_comercial", length = 100)
    private String nombreComercial;

    @Column(name = "direccion_fiscal", nullable = false, length = 200)
    private String direccionFiscal;

    @Column(length = 6)
    private String ubigeo;

    protected Empresa() {
    }

    public Empresa(String ruc, String razonSocial, String nombreComercial, String direccionFiscal, String ubigeo) {
        actualizar(ruc, razonSocial, nombreComercial, direccionFiscal, ubigeo);
    }

    public final void actualizar(String ruc, String razonSocial, String nombreComercial, String direccionFiscal,
            String ubigeo) {
        this.ruc = ruc;
        this.razonSocial = razonSocial;
        this.nombreComercial = nombreComercial;
        this.direccionFiscal = direccionFiscal;
        this.ubigeo = ubigeo;
    }

    public String getRuc() {
        return ruc;
    }

    public String getRazonSocial() {
        return razonSocial;
    }

    public String getNombreComercial() {
        return nombreComercial;
    }

    public String getDireccionFiscal() {
        return direccionFiscal;
    }

    public String getUbigeo() {
        return ubigeo;
    }
}

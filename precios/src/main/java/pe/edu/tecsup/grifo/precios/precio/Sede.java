package pe.edu.tecsup.grifo.precios.precio;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "sede")
public class Sede {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "codigo")
    private String codigo;

    @Column(name = "nombre")
    private String nombre;

    @Column(name = "planta")
    private String planta;

    @Column(name = "activa")
    private boolean activa;

    protected Sede() {
    }

    public Sede(String codigo, String nombre, String planta) {
        this.codigo = codigo;
        this.nombre = nombre;
        this.planta = planta;
        this.activa = true;
    }

    public void cambiar(String nombre, String planta, boolean activa) {
        this.nombre = nombre;
        this.planta = planta;
        this.activa = activa;
    }

    public Long getId() {
        return id;
    }

    public String getCodigo() {
        return codigo;
    }

    public String getNombre() {
        return nombre;
    }

    public String getPlanta() {
        return planta;
    }

    public boolean getActiva() {
        return activa;
    }
}

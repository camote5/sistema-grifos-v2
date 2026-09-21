package pe.edu.tecsup.grifo.usuario;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Rol del sistema: ADMIN, CAJERO o PLAYERO. Tabla creada por datos/migraciones (GRIFO-12). */
@Entity
@Table(name = "rol")
public class Rol {

    @Id
    private Short id;

    @Column(nullable = false, unique = true)
    private String codigo;

    @Column(nullable = false)
    private String nombre;

    protected Rol() {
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
}

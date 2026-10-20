package pe.edu.tecsup.grifo.trabajador;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

/**
 * Trabajador del grifo. Tabla creada por datos/migraciones.
 *
 * Por ahora solo se lee: los despachos (GRIFO-38) guardan qué trabajador atendió, y se obtiene del
 * usuario que inicia sesión (usuario.trabajador_id). El registro y la gestión de trabajadores es
 * GRIFO-58.
 */
@Entity
@Immutable
@Table(name = "trabajador")
public class Trabajador {

    @Id
    private Integer id;

    @Column(nullable = false, length = 8)
    private String dni;

    @Column(nullable = false, length = 80)
    private String nombres;

    @Column(nullable = false, length = 80)
    private String apellidos;

    @Column(nullable = false)
    private boolean activo;

    protected Trabajador() {
    }

    public Integer getId() {
        return id;
    }

    public String getDni() {
        return dni;
    }

    public String getNombres() {
        return nombres;
    }

    public String getApellidos() {
        return apellidos;
    }

    public String nombreCompleto() {
        return nombres + " " + apellidos;
    }

    public boolean estaActivo() {
        return activo;
    }
}

package pe.edu.tecsup.grifo.trabajador;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;

/**
 * Trabajador del grifo (la persona). Su usuario, si tiene, es la cuenta con la que entra al
 * sistema: usuario.trabajador_id. Los despachos guardan el trabajador que atendió, así que un
 * operador sin trabajador activo no puede vender.
 */
@Entity
@Table(name = "trabajador")
public class Trabajador {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false, unique = true, length = 8)
    private String dni;

    @Column(nullable = false, length = 80)
    private String nombres;

    @Column(nullable = false, length = 80)
    private String apellidos;

    @Column(length = 15)
    private String telefono;

    @Column(name = "fecha_ingreso", nullable = false)
    private LocalDate fechaIngreso;

    @Column(nullable = false)
    private boolean activo = true;

    protected Trabajador() {
    }

    public Trabajador(String dni, String nombres, String apellidos, String telefono, LocalDate fechaIngreso) {
        this.dni = dni;
        this.nombres = nombres;
        this.apellidos = apellidos;
        this.telefono = telefono;
        this.fechaIngreso = fechaIngreso;
    }

    /** La fecha de ingreso es el inicio de su primer contrato (4.24). */
    public void ingresarDesde(LocalDate fecha) {
        this.fechaIngreso = fecha;
    }

    public void actualizar(String nombres, String apellidos, String telefono, boolean activo) {
        this.nombres = nombres;
        this.apellidos = apellidos;
        this.telefono = telefono;
        this.activo = activo;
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

    public String getTelefono() {
        return telefono;
    }

    public LocalDate getFechaIngreso() {
        return fechaIngreso;
    }

    public String nombreCompleto() {
        return nombres + " " + apellidos;
    }

    public boolean estaActivo() {
        return activo;
    }
}

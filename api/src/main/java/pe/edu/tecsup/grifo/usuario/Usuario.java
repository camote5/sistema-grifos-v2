package pe.edu.tecsup.grifo.usuario;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.trabajador.Trabajador;

/**
 * Usuario que inicia sesión en el panel o en la app. Tabla creada por datos/migraciones (GRIFO-12).
 *
 * La contraseña nunca se guarda: solo su hash BCrypt.
 */
@Entity
@Table(name = "usuario")
public class Usuario {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false, unique = true, length = 40)
    private String username;

    @Column(unique = true, length = 120)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "rol_id", nullable = false)
    private Rol rol;

    @Column(name = "trabajador_id")
    private Integer trabajadorId;

    /** Solo lectura: la persona vinculada, para mostrar su nombre. Se cambia con trabajadorId. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "trabajador_id", insertable = false, updatable = false)
    private Trabajador trabajador;

    @Column(nullable = false)
    private boolean activo = true;

    @Column(name = "creado_en", nullable = false, updatable = false)
    private OffsetDateTime creadoEn = Fechas.ahora();

    protected Usuario() {
    }

    public Usuario(String username, String email, String passwordHash, Rol rol) {
        this(username, email, passwordHash, rol, null);
    }

    public Usuario(String username, String email, String passwordHash, Rol rol, Integer trabajadorId) {
        this.username = username;
        this.email = email;
        this.passwordHash = passwordHash;
        this.rol = rol;
        this.trabajadorId = trabajadorId;
    }

    public Integer getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public Rol getRol() {
        return rol;
    }

    public Integer getTrabajadorId() {
        return trabajadorId;
    }

    /** El nombre que ven las pantallas: el del trabajador vinculado o, si no tiene, el usuario. */
    public String nombreVisible() {
        return trabajador != null ? trabajador.nombreCompleto() : username;
    }

    public boolean estaActivo() {
        return activo;
    }

    public void desactivar() {
        this.activo = false;
    }

    /** Cambios del administrador: correo, rol, trabajador vinculado y si está activo. */
    public void actualizar(String email, Rol rol, Integer trabajadorId, boolean activo) {
        this.email = email;
        this.rol = rol;
        this.trabajadorId = trabajadorId;
        this.activo = activo;
    }

    public void cambiarClave(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public OffsetDateTime getCreadoEn() {
        return creadoEn;
    }
}

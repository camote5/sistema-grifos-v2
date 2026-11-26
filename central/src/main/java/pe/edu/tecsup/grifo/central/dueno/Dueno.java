package pe.edu.tecsup.grifo.central.dueno;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

/** La cuenta del dueño: solo existe en el centro; ninguna sede la guarda. */
@Entity
@Table(name = "dueno")
public class Dueno {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false, unique = true, length = 50)
    private String username;

    @Column(nullable = false, length = 120)
    private String nombre;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(nullable = false)
    private boolean activo = true;

    @Column(name = "intentos_fallidos", nullable = false)
    private short intentosFallidos;

    @Column(name = "bloqueado_hasta")
    private OffsetDateTime bloqueadoHasta;

    protected Dueno() {
    }

    public Dueno(String username, String nombre, String passwordHash) {
        this.username = username;
        this.nombre = nombre;
        this.passwordHash = passwordHash;
    }

    public boolean estaEnEspera(OffsetDateTime ahora) {
        return bloqueadoHasta != null && bloqueadoHasta.isAfter(ahora);
    }

    /** Cuenta un fallo; al llegar al máximo la cuenta espera. Devuelve los intentos que quedan. */
    public int fallo(int maximo, OffsetDateTime hasta) {
        intentosFallidos++;
        if (intentosFallidos >= maximo) {
            bloqueadoHasta = hasta;
            intentosFallidos = 0;
            return 0;
        }
        return maximo - intentosFallidos;
    }

    public void ingresoCorrecto() {
        intentosFallidos = 0;
        bloqueadoHasta = null;
    }

    public void cambiarClave(String hash) {
        this.passwordHash = hash;
    }

    public Integer getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public String getNombre() {
        return nombre;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public boolean isActivo() {
        return activo;
    }
}

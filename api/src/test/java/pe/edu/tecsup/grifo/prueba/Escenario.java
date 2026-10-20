package pe.edu.tecsup.grifo.prueba;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import pe.edu.tecsup.grifo.comun.Secretos;

/**
 * Una estación propia lista para vender, armada con SQL (v2): sus cuatro series, empresa, producto
 * con precio 16.50, tanque,
 * dos islas con una manguera cada una, una terminal de playa en la isla 1 y los usuarios admin,
 * dos operadores (con trabajador) y dueño. Los códigos y usuarios llevan un prefijo para que una
 * prueba con commits reales no choque con las demás.
 */
public final class Escenario {

    public static final String CLAVE = "clave-segura-123";
    private static final String CREDENCIAL_PLAYA = "credencial-terminal-de-playa-";
    public static final BigDecimal PRECIO = new BigDecimal("16.50");

    public final String prefijo;
    /** La estación propia del escenario: así los reportes y el monitoreo solo ven sus datos. */
    public short estacion;
    public String estacionCodigo;
    public String serieFactura;
    public String serieBoleta;
    public String serieNotaFactura;
    public String serieNotaBoleta;
    public int admin;
    public int operador;
    public int otroOperador;
    public int dueno;
    public int producto;
    public int tanque;
    public int isla;
    public int otraIsla;
    public int manguera;
    public int mangueraOtraIsla;
    public int terminal;
    private int trabajador1;
    private int trabajador2;

    private Escenario(String prefijo) {
        this.prefijo = prefijo;
    }

    /** El escenario de las pruebas con transacción: prefijo "v" y empresa de prueba. */
    public static Escenario preparar(JdbcTemplate jdbc, PasswordEncoder encoder) {
        return preparar(jdbc, encoder, "v", true);
    }

    /**
     * conEmpresa reemplaza los datos de la empresa: solo dentro de una transacción que se revierte,
     * para no pisar los de la base de desarrollo.
     */
    public static Escenario preparar(JdbcTemplate jdbc, PasswordEncoder encoder, String prefijo, boolean conEmpresa) {
        Escenario e = new Escenario(prefijo);
        String P = prefijo.toUpperCase();
        String hash = encoder.encode(CLAVE);
        String dni = String.format("98%02d", Math.abs(prefijo.hashCode()) % 100);
        int trabajador1 = e.trabajador1 = jdbc.queryForObject("INSERT INTO trabajador (dni, nombres, apellidos) "
                + "VALUES (?, 'Rosa', 'Quispe') RETURNING id", Integer.class, dni + "0001");
        int trabajador2 = e.trabajador2 = jdbc.queryForObject("INSERT INTO trabajador (dni, nombres, apellidos) "
                + "VALUES (?, 'Luis', 'Mamani') RETURNING id", Integer.class, dni + "0002");
        e.admin = usuario(jdbc, prefijo + ".admin", hash, "ADMIN", null);
        e.operador = usuario(jdbc, prefijo + ".operador", hash, "OPERADOR", trabajador1);
        e.otroOperador = usuario(jdbc, prefijo + ".operador2", hash, "OPERADOR", trabajador2);
        e.dueno = usuario(jdbc, prefijo + ".dueno", hash, "DUENO", null);

        e.estacionCodigo = P + "-EST";
        e.estacion = jdbc.queryForObject("INSERT INTO estacion (codigo, nombre, direccion, codigo_sunat) "
                + "VALUES (?, 'Estación de prueba', 'Av. Prueba 1', ?) RETURNING id", Short.class, e.estacionCodigo,
                String.valueOf(9000 + Math.abs(prefijo.hashCode()) % 1000));
        e.serieFactura = "F" + P + "90";
        e.serieBoleta = "B" + P + "90";
        e.serieNotaFactura = "F" + P + "91";
        e.serieNotaBoleta = "B" + P + "91";
        for (String[] serie : new String[][] {{"01", e.serieFactura}, {"03", e.serieBoleta},
                {"07", e.serieNotaFactura}, {"07", e.serieNotaBoleta}}) {
            jdbc.update("INSERT INTO serie_comprobante (estacion_id, tipo, serie) VALUES (?, ?, ?)", e.estacion,
                    serie[0], serie[1]);
        }

        if (conEmpresa) {
            jdbc.update("""
                    INSERT INTO empresa (id, ruc, razon_social, direccion_fiscal)
                    VALUES (1, '20131312955', 'Grifos de Prueba S.A.C.', 'Av. Principal 100, Lima')
                    ON CONFLICT (id) DO UPDATE SET ruc = EXCLUDED.ruc, razon_social = EXCLUDED.razon_social""");
        }
        e.producto = jdbc.queryForObject("INSERT INTO producto (codigo, nombre, tipo, unidad) "
                + "VALUES (?, 'Gasohol 90', 'COMBUSTIBLE', 'GAL') RETURNING id", Integer.class, P + "-G90");
        jdbc.update("INSERT INTO precio_producto (producto_id, precio, vigente_desde, registrado_por) "
                + "VALUES (?, ?, now() - interval '1 day', ?)", e.producto, PRECIO, e.admin);
        e.tanque = jdbc.queryForObject("INSERT INTO tanque (estacion_id, codigo, producto_id, capacidad_gal, "
                + "nivel_minimo_gal, nivel_critico_gal) VALUES (?, ?, ?, 10000, 1500, 500) RETURNING id",
                Integer.class, e.estacion, P + "-TQ", e.producto);
        e.isla = isla(jdbc, e.estacion, P + "-I1");
        e.otraIsla = isla(jdbc, e.estacion, P + "-I2");
        e.manguera = manguera(jdbc, e.isla, P + "-S1", e.tanque);
        e.mangueraOtraIsla = manguera(jdbc, e.otraIsla, P + "-S2", e.tanque);
        e.terminal = jdbc.queryForObject("INSERT INTO terminal (estacion_id, isla_id, codigo, nombre, credencial_hash, "
                + "activada_en) VALUES (?, ?, ?, 'Playa 1', ?, now()) RETURNING id", Integer.class, e.estacion,
                e.isla, P + "-T1", Secretos.sha256(CREDENCIAL_PLAYA + prefijo));
        return e;
    }

    /**
     * Inicia sesión y devuelve el token. Usuarios del escenario: prefijo.admin, prefijo.operador,
     * prefijo.operador2 y prefijo.dueno. El dueño entra sin terminal; los demás, desde la de playa.
     */
    public static String entrar(MockMvc mvc, String username) throws Exception {
        String prefijo = username.substring(0, username.indexOf('.'));
        String terminal = username.endsWith(".dueno") ? ""
                : ",\"terminal\":\"" + CREDENCIAL_PLAYA + prefijo + "\"";
        String respuesta = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + CLAVE + "\"" + terminal + "}"))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(respuesta, "$.token");
    }

    /** Borra todo lo que creó el escenario y lo que se vendió en él (pruebas con commits reales). */
    public void limpiar(JdbcTemplate jdbc) {
        String ventas = "SELECT id FROM venta WHERE terminal_id = " + terminal;
        String usuarios = admin + ", " + operador + ", " + otroOperador + ", " + dueno;
        jdbc.update("DELETE FROM comprobante WHERE comprobante_ref_id IN (SELECT id FROM comprobante WHERE venta_id IN ("
                + ventas + "))");
        jdbc.update("DELETE FROM comprobante WHERE venta_id IN (" + ventas + ")");
        jdbc.update("DELETE FROM pago_venta WHERE venta_id IN (" + ventas + ")");
        jdbc.update("DELETE FROM venta_detalle WHERE venta_id IN (" + ventas + ")");
        jdbc.update("DELETE FROM venta WHERE terminal_id = ?", terminal);
        jdbc.update("DELETE FROM despacho WHERE manguera_id IN (?, ?)", manguera, mangueraOtraIsla);
        jdbc.update("DELETE FROM movimiento_caja WHERE turno_caja_id IN (SELECT id FROM turno_caja WHERE operador_id IN ("
                + usuarios + "))");
        jdbc.update("DELETE FROM turno_caja WHERE operador_id IN (" + usuarios + ")");
        jdbc.update("DELETE FROM sesion_terminal WHERE usuario_id IN (" + usuarios + ")");
        jdbc.update("DELETE FROM terminal WHERE id = ?", terminal);
        jdbc.update("DELETE FROM manguera WHERE id IN (?, ?)", manguera, mangueraOtraIsla);
        jdbc.update("DELETE FROM surtidor WHERE isla_id IN (?, ?)", isla, otraIsla);
        jdbc.update("DELETE FROM isla WHERE id IN (?, ?)", isla, otraIsla);
        jdbc.update("DELETE FROM tanque WHERE id = ?", tanque);
        jdbc.update("DELETE FROM precio_producto WHERE producto_id = ?", producto);
        jdbc.update("DELETE FROM producto WHERE id = ?", producto);
        jdbc.update("DELETE FROM usuario WHERE id IN (" + usuarios + ")");
        jdbc.update("DELETE FROM trabajador WHERE id IN (?, ?)", trabajador1, trabajador2);
        jdbc.update("DELETE FROM serie_comprobante WHERE estacion_id = ?", estacion);
        jdbc.update("DELETE FROM estacion WHERE id = ?", estacion);
    }

    private static int usuario(JdbcTemplate jdbc, String username, String hash, String rol, Integer trabajador) {
        return jdbc.queryForObject("INSERT INTO usuario (username, password_hash, rol_id, trabajador_id) "
                + "VALUES (?, ?, (SELECT id FROM rol WHERE codigo = ?), ?) RETURNING id", Integer.class, username, hash,
                rol, trabajador);
    }

    private static int isla(JdbcTemplate jdbc, short estacion, String codigo) {
        return jdbc.queryForObject("INSERT INTO isla (estacion_id, codigo, nombre) VALUES (?, ?, 'Isla') RETURNING id",
                Integer.class, estacion, codigo);
    }

    private static int manguera(JdbcTemplate jdbc, int isla, String surtidor, int tanque) {
        int idSurtidor = jdbc.queryForObject("INSERT INTO surtidor (isla_id, codigo) VALUES (?, ?) RETURNING id",
                Integer.class, isla, surtidor);
        return jdbc.queryForObject("INSERT INTO manguera (surtidor_id, tanque_id, numero) VALUES (?, ?, 1) RETURNING id",
                Integer.class, idSurtidor, tanque);
    }
}

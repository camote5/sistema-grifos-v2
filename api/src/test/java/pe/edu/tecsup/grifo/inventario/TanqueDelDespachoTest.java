package pe.edu.tecsup.grifo.inventario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.Playa;

/**
 * El tanque guardado en cada despacho (docs/v2/backend.md 4.13). Criterios:
 * 1. Reasignar una manguera no cambia el stock ni la merma ya calculados de ningún tanque.
 * 2. Lo que se vende después sale del tanque nuevo.
 * 3. La terminal ve los códigos de surtidor y manguera.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TanqueDelDespachoTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Escenario e;
    private String admin;
    private int otroTanque;
    private int otroRamal;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder);
        admin = Escenario.entrar(mvc, "v.admin");
        int premium = jdbc.queryForObject("INSERT INTO producto (codigo, nombre, tipo, unidad, letra_ramal) "
                + "VALUES ('TD-PRE', 'Premium', 'COMBUSTIBLE', 'GAL', 'P') RETURNING id", Integer.class);
        otroTanque = jdbc.queryForObject("INSERT INTO tanque (estacion_id, codigo, producto_id, capacidad_gal, "
                + "nivel_minimo_gal, nivel_critico_gal) VALUES (?, 'TD-TQP', ?, 10000, 1500, 500) RETURNING id",
                Integer.class, e.estacion, premium);
        otroRamal = Playa.ramal(jdbc, otroTanque);
        jdbc.update("INSERT INTO medicion_tanque (tanque_id, fecha_hora, volumen_gal, origen) "
                + "VALUES (?, now() - interval '3 hours', 5000, 'MANUAL'), (?, now() - interval '1 minute', 4985, 'MANUAL')",
                e.tanque, e.tanque);
        despachar(e.manguera, "10");
    }

    @Test
    void reasignarNoCambiaElStockNiLaMermaPasados() throws Exception {
        String mermaAntes = merma(e.tanque);
        reasignar().andExpect(status().isOk());

        stock(e.tanque).andExpect(jsonPath("$.despachadoGal").value(10.0));
        stock(otroTanque).andExpect(jsonPath("$.despachadoGal").value(0.0));
        assertThat(merma(e.tanque)).isEqualTo(mermaAntes);
    }

    @Test
    void laVentaSiguienteSaleDelTanqueNuevo() throws Exception {
        reasignar().andExpect(status().isOk());
        despachar(e.manguera, "4");

        stock(e.tanque).andExpect(jsonPath("$.despachadoGal").value(10.0));
        stock(otroTanque).andExpect(jsonPath("$.despachadoGal").value(4.0));
    }

    @Test
    void elPanelDeLaTerminalMuestraLosCodigos() throws Exception {
        mvc.perform(get("/api/v1/terminales/actual").header("Authorization", "Bearer " + Escenario.entrar(mvc, "v.operador")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.surtidores[0].codigo").value("S1-IV-I1"))
                .andExpect(jsonPath("$.surtidores[0].mangueras[0].codigo").value("M-1-V-I1"))
                .andExpect(jsonPath("$.combustibles[0].mangueras[0].codigo").value("M-1-V-I1"));
    }

    // ---------- utilidades ----------

    private void despachar(int manguera, String galones) {
        jdbc.update("""
                INSERT INTO despacho (uuid_dispositivo, manguera_id, trabajador_id, fecha_hora, galones, precio_unitario,
                                      monto, sincronizado_en)
                VALUES (gen_random_uuid(), ?, (SELECT trabajador_id FROM usuario WHERE id = ?), now() - interval '1 hour',
                        ?::numeric, 16.50, 16.50 * ?::numeric, now())""", manguera, e.operador, galones, galones);
    }

    private org.springframework.test.web.servlet.ResultActions reasignar() throws Exception {
        int surtidor = jdbc.queryForObject("SELECT surtidor_id FROM manguera WHERE id = ?", Integer.class, e.manguera);
        return mvc.perform(put("/api/v1/islas/" + e.isla + "/surtidores/" + surtidor + "/mangueras/" + e.manguera)
                .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"ramalId\":" + otroRamal + ",\"activo\":true}"));
    }

    private org.springframework.test.web.servlet.ResultActions stock(int tanque) throws Exception {
        return mvc.perform(get("/api/v1/tanques/" + tanque + "/stock").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk());
    }

    private String merma(int tanque) throws Exception {
        return mvc.perform(get("/api/v1/tanques/" + tanque + "/merma").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }
}

package pe.edu.tecsup.grifo.credito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/**
 * Dos cargas a crédito simultáneas de la misma placa no pasan juntas el tope del día: la fila del
 * cliente se bloquea antes de sumar lo cargado. Transacciones reales; prefijo "k", borra lo suyo.
 */
@SpringBootTest
@AutoConfigureMockMvc
class VentaACreditoConcurrenteTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Escenario e;
    private String operador;
    private int cliente;
    private int unidad;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder, "k", false);
        operador = Escenario.entrar(mvc, "k.operador");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":100}"));
        cliente = jdbc.queryForObject("INSERT INTO cliente (ruc, razon_social, limite_credito) VALUES "
                + "('20601234565', 'Taxis Concurrentes S.A.C.', 1000) RETURNING id", Integer.class);
        unidad = jdbc.queryForObject("INSERT INTO unidad_cliente (cliente_id, placa, tope_por_dia) "
                + "VALUES (?, 'KKK111', 150) RETURNING id", Integer.class, cliente);
    }

    @AfterEach
    void limpiar() {
        jdbc.update("DELETE FROM movimiento_credito WHERE cliente_id = ?", cliente);
        e.limpiar(jdbc);
        jdbc.update("DELETE FROM unidad_cliente WHERE cliente_id = ?", cliente);
        jdbc.update("DELETE FROM cliente WHERE id = ?", cliente);
    }

    @Test
    void dosVentasSimultaneasNoSuperanElTopeDelDia() throws Exception {
        ExecutorService hilos = Executors.newFixedThreadPool(2);
        List<Future<Integer>> estados = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            int km = 1000 + i;
            Callable<Integer> venta = () -> mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(VentaJson.factura("20601234565", "Taxis Concurrentes S.A.C.").importe(e.manguera, "80.00")
                            .pago("CREDITO", "80.00").aCreditoDe(cliente).unidad(unidad, km).json()))
                    .andReturn().getResponse().getStatus();
            estados.add(hilos.submit(venta));
        }
        List<Integer> resultado = new ArrayList<>();
        for (Future<Integer> f : estados) {
            resultado.add(f.get());
        }
        hilos.shutdown();
        assertThat(resultado).containsExactlyInAnyOrder(201, 422);
    }
}

package pe.edu.tecsup.grifo.credito;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.cliente.Cliente;
import pe.edu.tecsup.grifo.cliente.ClienteRepository;

/** Modelo de las líneas de crédito (V19, docs/superpowers/specs/2026-11-06-lineas-de-credito-design.md). */
@SpringBootTest
@Transactional
class ModeloCreditoTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ClienteRepository clientes;
    @Autowired
    private UnidadClienteRepository unidades;
    @Autowired
    private MovimientoCreditoRepository movimientos;

    @Test
    void unidadYMovimientoSeGuardanYSeLeen() {
        Cliente cliente = clientes.save(new Cliente("20601234565", "Taxis de Prueba S.A.C.", null, null, null,
                new BigDecimal("10000.00")));
        UnidadCliente unidad = unidades.save(new UnidadCliente(cliente, "ABC123", "Toyota Yaris", null, null));
        MovimientoCredito consumo = movimientos.save(new MovimientoCredito(cliente, LocalDate.of(2026, 11, 1),
                MovimientoCredito.CONSUMO, new BigDecimal("33.00"), null, null,
                OffsetDateTime.parse("2026-11-06T10:00:00-05:00"), null));

        assertThat(unidades.findById(unidad.getId()).orElseThrow().getPlaca()).isEqualTo("ABC123");
        MovimientoCredito leido = movimientos.porCliente(cliente.getId()).getFirst();
        assertThat(leido.getId()).isEqualTo(consumo.getId());
        assertThat(leido.getTipo()).isEqualTo("CONSUMO");
        assertThat(leido.getPeriodo()).isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(clientes.findById(cliente.getId()).orElseThrow().getEstadoLinea()).isEqualTo("ACTIVA");
    }

    @Test
    void laDeudaPuedeSuperarElLimite() {
        Cliente cliente = clientes.save(new Cliente("20601234565", "Taxis de Prueba S.A.C.", null, null, null,
                new BigDecimal("100.00")));
        clientes.flush();
        jdbc.update("UPDATE cliente SET saldo_pendiente = limite_credito + 1 WHERE id = ?", cliente.getId());
        assertThat(jdbc.queryForObject("SELECT saldo_pendiente FROM cliente WHERE id = ?", BigDecimal.class,
                cliente.getId())).isEqualByComparingTo("101.00");
    }

    @Test
    void v21CreaElIndiceDeUnidadYElUuidDePago() {
        assertThat(jdbc.queryForList("SELECT indexname FROM pg_indexes WHERE indexname IN "
                + "('ix_venta_unidad_fecha', 'ux_pago_cliente_uuid')", String.class))
                .containsExactlyInAnyOrder("ix_venta_unidad_fecha", "ux_pago_cliente_uuid");
    }
}

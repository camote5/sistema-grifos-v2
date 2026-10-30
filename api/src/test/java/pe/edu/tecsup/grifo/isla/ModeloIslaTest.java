package pe.edu.tecsup.grifo.isla;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.estacion.Estacion;
import pe.edu.tecsup.grifo.estacion.EstacionRepository;
import pe.edu.tecsup.grifo.producto.Producto;
import pe.edu.tecsup.grifo.producto.ProductoRepository;
import pe.edu.tecsup.grifo.tanque.Ramal;
import pe.edu.tecsup.grifo.tanque.RamalRepository;
import pe.edu.tecsup.grifo.tanque.Tanque;
import pe.edu.tecsup.grifo.tanque.TanqueRepository;

/**
 * Pruebas de GRIFO-30: la estructura física del grifo (isla → surtidor → manguera) está mapeada
 * contra las tablas de la migración V1, y cada manguera indica qué producto despacha a través
 * del tanque del que toma combustible. Corren contra PostgreSQL real.
 */
@SpringBootTest
@Transactional
class ModeloIslaTest {

    @Autowired
    private IslaRepository islas;
    @Autowired
    private EstacionRepository estaciones;
    @Autowired
    private SurtidorRepository surtidores;
    @Autowired
    private MangueraRepository mangueras;
    @Autowired
    private TanqueRepository tanques;
    @Autowired
    private ProductoRepository productos;
    @Autowired
    private RamalRepository ramales;
    @Autowired
    private EntityManager em;

    private Tanque tanqueDiesel;

    @BeforeEach
    void preparar() {
        Producto diesel = productos.save(new Producto("M-DB5", "Diésel B5", "COMBUSTIBLE", "GAL"));
        tanqueDiesel = tanques.save(new Tanque(e01(), "M-TQ-DB5", diesel, new BigDecimal("8000"),
                new BigDecimal("1200"), new BigDecimal("400")));
    }

    private Ramal ramal(int numero) {
        return ramales.save(new Ramal(tanqueDiesel, (short) numero, "MD-R-" + numero));
    }

    @Test
    void laEstructuraIslaSurtidorMangueraSeGuardaYSeLeeCompleta() {
        Isla isla = islas.save(new Isla(e01(), "M-I1", "Isla norte"));
        Surtidor surtidor = surtidores.save(new Surtidor(isla, (short) 1));
        mangueras.save(new Manguera(surtidor, ramal(1), (short) 1));
        mangueras.save(new Manguera(surtidor, ramal(2), (short) 2));
        em.flush();
        em.clear();

        Isla leida = islas.findById(isla.getId()).orElseThrow();

        assertThat(leida.getSurtidores()).extracting(Surtidor::getCodigo).containsExactly("S1-IM-I1");
        assertThat(leida.getSurtidores().getFirst().getMangueras()).extracting(Manguera::getNumero)
                .containsExactly((short) 1, (short) 2);
    }

    @Test
    void cadaMangueraIndicaQueProductoDespachaPorSuTanque() {
        Isla isla = islas.save(new Isla(e01(), "M-I2", "Isla sur"));
        Surtidor surtidor = surtidores.save(new Surtidor(isla, (short) 1));
        Manguera manguera = mangueras.save(new Manguera(surtidor, ramal(1), (short) 1));
        em.flush();
        em.clear();

        Manguera leida = mangueras.findById(manguera.getId()).orElseThrow();

        assertThat(leida.getTanque().getCodigo()).isEqualTo("M-TQ-DB5");
        assertThat(leida.getTanque().getProducto().getNombre()).isEqualTo("Diésel B5");
        assertThat(leida.getSurtidor().getIsla().getCodigo()).isEqualTo("M-I2");
    }

    @Test
    void laBaseNoPermiteRepetirElNumeroDeMangueraEnUnSurtidor() {
        Surtidor surtidor = surtidores.save(new Surtidor(islas.save(new Isla(e01(), "M-I3", "Isla 3")), (short) 1));
        mangueras.saveAndFlush(new Manguera(surtidor, ramal(1), (short) 1));

        assertThatThrownBy(() -> mangueras.saveAndFlush(new Manguera(surtidor, ramal(2), (short) 1)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void laBaseNoPermiteRepetirElCodigoDeIsla() {
        islas.saveAndFlush(new Isla(e01(), "M-REP", "Una"));

        assertThatThrownBy(() -> islas.saveAndFlush(new Isla(e01(), "M-REP", "Otra")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    /** La estación principal que crea la migración V2. */
    private Estacion e01() {
        return estaciones.findByCodigo("E01").orElseThrow();
    }
}

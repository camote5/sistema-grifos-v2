package pe.edu.tecsup.grifo.precios.precio;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.precios.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.precios.comun.ReglaDeNegocioException;

/** Sedes del dueño. Una sede nueva o reactivada se pone al día de inmediato con la lista que ya rige. */
@Service
public class ServicioDeSedes {

    private final SedeRepository sedes;
    private final ServicioDePrecios precios;
    private final JdbcTemplate jdbc;

    public ServicioDeSedes(SedeRepository sedes, ServicioDePrecios precios, JdbcTemplate jdbc) {
        this.sedes = sedes;
        this.precios = precios;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<Sede> listar() {
        return sedes.findAll().stream().sorted(java.util.Comparator.comparing(Sede::getCodigo)).toList();
    }

    /** Crea la sede con los mismos parámetros que la primera sede por combustible, y calcula su primer precio. */
    @Transactional
    public Sede crear(String codigo, String nombre, String planta) {
        if (sedes.findByCodigo(codigo).isPresent()) {
            throw new ReglaDeNegocioException("Ya existe la sede " + codigo);
        }
        Sede sede = sedes.save(new Sede(codigo, nombre, planta));
        // parámetros iniciales: los de la sede más antigua (flete, margen y límites del dueño)
        jdbc.update("INSERT INTO parametro (sede_id, producto_id, flete, margen, margen_minimo, redondeo,"
                + " max_cambio, max_cambio_dia, max_salto_lista) SELECT ?, producto_id, flete, margen, margen_minimo,"
                + " redondeo, max_cambio, max_cambio_dia, max_salto_lista FROM parametro WHERE sede_id ="
                + " (SELECT min(sede_id) FROM parametro)", sede.getId());
        ponerAlDia();
        return sede;
    }

    @Transactional
    public Sede cambiar(String codigo, String nombre, String planta, boolean activa) {
        Sede sede = sedes.bloquearPorCodigo(codigo)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la sede " + codigo));
        sede.cambiar(nombre, planta, activa);
        if (activa) {
            ponerAlDia();
        }
        return sede;
    }

    private void ponerAlDia() {
        sedes.flush();
        precios.calcularUltimaLista();
        precios.publicarPendientes();
    }
}

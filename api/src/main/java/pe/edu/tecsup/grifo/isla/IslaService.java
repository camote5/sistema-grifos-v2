package pe.edu.tecsup.grifo.isla;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.correccion.Correcciones;
import pe.edu.tecsup.grifo.correccion.HistorialConfiguracion;
import pe.edu.tecsup.grifo.estacion.Estacion;
import pe.edu.tecsup.grifo.estacion.EstacionService;
import pe.edu.tecsup.grifo.isla.dto.IslaResponse;
import pe.edu.tecsup.grifo.isla.dto.Solicitudes.IslaActualizacion;
import pe.edu.tecsup.grifo.isla.dto.Solicitudes.IslaRequest;
import pe.edu.tecsup.grifo.isla.dto.Solicitudes.MangueraActualizacion;
import pe.edu.tecsup.grifo.isla.dto.Solicitudes.MangueraRequest;
import pe.edu.tecsup.grifo.isla.dto.Solicitudes.SurtidorActualizacion;
import pe.edu.tecsup.grifo.tanque.Ramal;
import pe.edu.tecsup.grifo.tanque.RamalRepository;

/**
 * Configuración física del grifo (GRIFO-31): islas, sus surtidores y las mangueras de cada
 * surtidor. Todas las operaciones responden con la isla completa, que es lo que muestran el
 * panel y la app.
 */
@Service
public class IslaService {

    /** Islas numeradas que admite una estación (V14). */
    static final int MAXIMO_DE_ISLAS = 20;

    private final IslaRepository islas;
    private final SurtidorRepository surtidores;
    private final MangueraRepository mangueras;
    private final RamalRepository ramales;
    private final EstacionService estaciones;
    private final Correcciones correcciones;
    private final HistorialConfiguracion historial;
    private final JdbcTemplate jdbc;

    public IslaService(IslaRepository islas, SurtidorRepository surtidores, MangueraRepository mangueras,
            RamalRepository ramales, EstacionService estaciones, Correcciones correcciones,
            HistorialConfiguracion historial, JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.estaciones = estaciones;
        this.correcciones = correcciones;
        this.historial = historial;
        this.islas = islas;
        this.surtidores = surtidores;
        this.mangueras = mangueras;
        this.ramales = ramales;
    }

    @Transactional(readOnly = true)
    public List<IslaResponse> listar(boolean soloActivas, Short estacionId) {
        return islas.findAll().stream()
                .filter(i -> !soloActivas || i.estaActiva())
                .filter(i -> estacionId == null || i.getEstacion().getId().equals(estacionId))
                .sorted(Comparator.comparing((Isla i) -> i.getEstacion().getCodigo()).thenComparing(Isla::getCodigo))
                .map(IslaResponse::de)
                .toList();
    }

    @Transactional(readOnly = true)
    public IslaResponse buscar(Short id) {
        return IslaResponse.de(isla(id));
    }

    /**
     * Agrega la isla siguiente de la estación con sus dos terminales (V14): la isla n tiene las
     * terminales 2n−1 y 2n. La estación se bloquea para que dos pedidos seguidos no creen la misma.
     */
    @Transactional
    public IslaResponse agregarSiguiente(IslaRequest solicitud, Integer usuarioId) {
        Estacion estacion = estaciones.activa(solicitud.estacionId());
        jdbc.queryForList("SELECT id FROM estacion WHERE id = ? FOR UPDATE", estacion.getId());
        Integer ultima = jdbc.queryForObject("SELECT coalesce(max(numero), 0) FROM isla WHERE estacion_id = ?",
                Integer.class, estacion.getId());
        int siguiente = ultima + 1;
        if (siguiente > MAXIMO_DE_ISLAS) {
            throw new ReglaDeNegocioException("La estación " + estacion.getCodigo() + " ya tiene "
                    + MAXIMO_DE_ISLAS + " islas");
        }
        jdbc.queryForList("SELECT asegurar_islas(?::smallint, ?::smallint)", estacion.getId(), siguiente);
        Isla isla = islas.findByEstacionIdAndNumero(estacion.getId(), (short) siguiente).orElseThrow();
        historial.registrar(usuarioId, ISLA, isla.getId(), HistorialConfiguracion.CREAR, "Isla " + isla.getCodigo()
                + " agregada con las terminales " + (2 * siguiente - 1) + " y " + 2 * siguiente, null, datos(isla));
        return IslaResponse.de(isla);
    }

    /** Activar o desactivar, siempre. Código y nombre solo al corregir un error de registro (4.11). */
    @Transactional
    public IslaResponse actualizarIsla(Short id, IslaActualizacion cambios, Integer usuarioId) {
        Isla isla = isla(id);
        Map<String, Object> antes = datos(isla);
        String codigo = cambios.codigo() == null ? isla.getCodigo() : normalizar(cambios.codigo());
        if (isla.getNumero() != null && !codigo.equals(isla.getCodigo())) {
            throw new ReglaDeNegocioException("El número de la isla " + isla.getCodigo() + " no cambia");
        }
        String nombre = cambios.nombre().trim();
        if (!codigo.equals(isla.getCodigo()) || !nombre.equals(isla.getNombre())) {
            correcciones.puedeModificarIsla(id, "La isla " + isla.getCodigo(), isla.getCreadoEn());
            if (!codigo.equals(isla.getCodigo())
                    && islas.existsByEstacionIdAndCodigo(isla.getEstacion().getId(), codigo)) {
                throw new DatoDuplicadoException("La estación " + isla.getEstacion().getCodigo()
                        + " ya tiene una isla con el código " + codigo);
            }
            isla.corregir(codigo);
        }
        isla.actualizar(nombre, cambios.activo());
        historial.registrarSiCambio(usuarioId, ISLA, id, "Isla " + codigo + " modificada", antes, datos(isla));
        return IslaResponse.de(isla);
    }

    /** Solo una isla recién registrada, sin movimientos, sin surtidores ni terminales (4.11). */
    @Transactional
    public void eliminarIsla(Short id, Integer usuarioId) {
        Isla isla = isla(id);
        if (isla.getNumero() != null) {
            // Solo la última isla agregada, para que los números sigan seguidos; se lleva sus terminales.
            Integer ultima = jdbc.queryForObject("SELECT max(numero) FROM isla WHERE estacion_id = ?", Integer.class,
                    isla.getEstacion().getId());
            if (isla.getNumero() < ultima) {
                throw new ReglaDeNegocioException("Solo se puede quitar la última isla agregada (I-"
                        + String.format("%02d", ultima) + ")");
            }
            correcciones.puedeEliminarIslaNumerada(id, "La isla " + isla.getCodigo(), isla.getCreadoEn());
            jdbc.update("DELETE FROM terminal WHERE isla_id = ?", id);
            quitarSurtidores(isla);
            historial.registrar(usuarioId, ISLA, id, HistorialConfiguracion.ELIMINAR,
                    "Isla " + isla.getCodigo() + " eliminada con sus terminales", datos(isla), null);
            islas.delete(isla);
            return;
        }
        correcciones.puedeEliminarIsla(id, "La isla " + isla.getCodigo(), isla.getCreadoEn());
        historial.registrar(usuarioId, ISLA, id, HistorialConfiguracion.ELIMINAR,
                "Isla " + isla.getCodigo() + " eliminada", datos(isla), null);
        quitarSurtidores(isla);
        islas.delete(isla);
    }

    @Transactional
    public IslaResponse crearSurtidor(Short islaId, Integer usuarioId) {
        Isla isla = isla(islaId);
        int ultimo = isla.getSurtidores().stream().mapToInt(Surtidor::getNumero).max().orElse(0);
        if (ultimo >= 9) {
            throw new ReglaDeNegocioException("La isla " + isla.getCodigo() + " ya tiene 9 surtidores");
        }
        Surtidor surtidor = surtidores.save(new Surtidor(isla, (short) (ultimo + 1)));
        isla.agregar(surtidor);
        historial.registrar(usuarioId, SURTIDOR, surtidor.getId(), HistorialConfiguracion.CREAR,
                "Surtidor " + surtidor.getCodigo() + " registrado en la isla " + isla.getCodigo(), null, datos(surtidor));
        return IslaResponse.de(isla);
    }

    /** Activar o desactivar, siempre. El código solo al corregir un error de registro (4.11). */
    @Transactional
    public IslaResponse actualizarSurtidor(Short islaId, Integer surtidorId, SurtidorActualizacion cambios,
            Integer usuarioId) {
        Surtidor surtidor = surtidorDe(islaId, surtidorId);
        Map<String, Object> antes = datos(surtidor);
        surtidor.cambiarActivo(cambios.activo());
        historial.registrarSiCambio(usuarioId, SURTIDOR, surtidorId, "Surtidor " + surtidor.getCodigo() + " modificado",
                antes, datos(surtidor));
        return IslaResponse.de(isla(islaId));
    }

    /** Solo un surtidor recién registrado, sin movimientos y sin mangueras (4.11). */
    @Transactional
    public IslaResponse eliminarSurtidor(Short islaId, Integer surtidorId, Integer usuarioId) {
        Surtidor surtidor = surtidorDe(islaId, surtidorId);
        if (surtidor.getNumero() == 1) {
            throw new ReglaDeNegocioException("El surtidor " + surtidor.getCodigo() + " no se quita: toda isla tiene su S1");
        }
        Surtidor ultimo = surtidor.getIsla().getSurtidores().stream().max(Comparator.comparing(Surtidor::getNumero))
                .orElseThrow();
        if (ultimo != surtidor) {
            throw new ReglaDeNegocioException("Solo se puede quitar el último surtidor de la isla (" + ultimo.getCodigo()
                    + ")");
        }
        correcciones.puedeEliminarSurtidor(surtidorId, "El surtidor " + surtidor.getCodigo(), surtidor.getCreadoEn());
        historial.registrar(usuarioId, SURTIDOR, surtidorId, HistorialConfiguracion.ELIMINAR,
                "Surtidor " + surtidor.getCodigo() + " eliminado", datos(surtidor), null);
        surtidor.getIsla().getSurtidores().remove(surtidor);
        surtidores.delete(surtidor);
        return IslaResponse.de(isla(islaId));
    }

    @Transactional
    public IslaResponse crearManguera(Short islaId, Integer surtidorId, MangueraRequest solicitud, Integer usuarioId) {
        Surtidor surtidor = surtidorDe(islaId, surtidorId);
        // Una alta a la vez por surtidor: dos simultáneas tomarían el mismo número libre.
        jdbc.queryForList("SELECT id FROM surtidor WHERE id = ? FOR UPDATE", surtidorId);
        // Los números del bloque no se reutilizan: cuentan también las mangueras desactivadas.
        List<Short> usados = jdbc.queryForList("SELECT numero FROM manguera WHERE surtidor_id = ?", Short.class,
                surtidorId);
        if (usados.size() >= 6) {
            throw new ReglaDeNegocioException("El surtidor " + surtidor.getCodigo() + " ya tiene sus 6 mangueras");
        }
        short numero = surtidor.primerNumeroDeManguera();
        while (usados.contains(numero)) {
            numero++;
        }
        Ramal ramal = ramalLibre(surtidor, solicitud.ramalId(), null);
        Manguera manguera = guardar(new Manguera(surtidor, ramal, numero), ramal);
        surtidor.agregar(manguera);
        historial.registrar(usuarioId, MANGUERA, manguera.getId(), HistorialConfiguracion.CREAR,
                "Manguera " + manguera.getCodigo() + " registrada en el surtidor " + surtidor.getCodigo() + " con el ramal "
                        + ramal.getCodigo(), null, datos(manguera));
        return IslaResponse.de(surtidor.getIsla());
    }

    /**
     * Activar o desactivar, siempre. El número y el tanque solo al corregir un error de registro
     * (4.11): el stock de cada tanque sale de los despachos de sus mangueras.
     */
    @Transactional
    public IslaResponse actualizarManguera(Short islaId, Integer surtidorId, Integer mangueraId,
            MangueraActualizacion cambios, Integer usuarioId) {
        Surtidor surtidor = surtidorDe(islaId, surtidorId);
        Manguera manguera = mangueraDe(surtidor, mangueraId);
        Map<String, Object> antes = datos(manguera);
        String descripcion = "Manguera " + manguera.getCodigo() + " modificada";
        // Reasignar es una excepción a 4.11: se permite siempre; las ventas pasadas guardan su tanque.
        if (!manguera.getRamal().getId().equals(cambios.ramalId())) {
            Ramal nuevo = ramalLibre(surtidor, cambios.ramalId(), manguera);
            descripcion = "Manguera " + manguera.getCodigo() + " reasignada de " + manguera.getRamal().getCodigo() + " a "
                    + nuevo.getCodigo();
            manguera.conectar(nuevo);
        } else if (cambios.activo() && !manguera.estaActiva()) {
            mangueras.findFirstByRamalIdAndActivoTrue(manguera.getRamal().getId()).ifPresent(otra -> {
                throw new ReglaDeNegocioException("El ramal " + manguera.getRamal().getCodigo()
                        + " ya alimenta la manguera " + otra.getCodigo() + "; reasígnala primero");
            });
            // Mientras estuvo inactiva, su ramal pudo retirarse o su tanque desactivarse.
            ramalLibre(surtidor, manguera.getRamal().getId(), manguera);
        }
        manguera.cambiarActivo(cambios.activo());
        guardar(manguera, manguera.getRamal());
        historial.registrarSiCambio(usuarioId, MANGUERA, mangueraId, descripcion, antes, datos(manguera));
        return IslaResponse.de(surtidor.getIsla());
    }

    /** Solo una manguera recién registrada y sin despachos ni lecturas (4.11). */
    @Transactional
    public IslaResponse eliminarManguera(Short islaId, Integer surtidorId, Integer mangueraId, Integer usuarioId) {
        Surtidor surtidor = surtidorDe(islaId, surtidorId);
        Manguera manguera = mangueraDe(surtidor, mangueraId);
        correcciones.puedeEliminarManguera(mangueraId, "La manguera " + manguera.getNumero(), manguera.getCreadoEn());
        historial.registrar(usuarioId, MANGUERA, mangueraId, HistorialConfiguracion.ELIMINAR, "Manguera "
                + manguera.getCodigo() + " del surtidor " + surtidor.getCodigo() + " eliminada", datos(manguera), null);
        surtidor.getMangueras().remove(manguera);
        mangueras.delete(manguera);
        return IslaResponse.de(surtidor.getIsla());
    }

    /** Los surtidores vacíos se van con su isla (toda isla tiene al menos su S1). */
    private void quitarSurtidores(Isla isla) {
        surtidores.deleteAll(isla.getSurtidores());
        isla.getSurtidores().clear();
    }

        // ---------- datos para el historial (4.11) ----------

    private static final String ISLA = "ISLA";
    private static final String SURTIDOR = "SURTIDOR";
    private static final String MANGUERA = "MANGUERA";

    private static Map<String, Object> datos(Isla i) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("estacion", i.getEstacion().getCodigo());
        d.put("codigo", i.getCodigo());
        d.put("nombre", i.getNombre());
        d.put("activo", i.estaActiva());
        return d;
    }

    private static Map<String, Object> datos(Surtidor s) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("isla", s.getIsla().getCodigo());
        d.put("codigo", s.getCodigo());
        d.put("activo", s.estaActivo());
        return d;
    }

    private static Map<String, Object> datos(Manguera m) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("surtidor", m.getSurtidor().getCodigo());
        d.put("codigo", m.getCodigo());
        d.put("ramal", m.getRamal().getCodigo());
        d.put("tanque", m.getTanque().getCodigo());
        d.put("producto", m.getTanque().getProducto().getCodigo());
        d.put("activo", m.estaActiva());
        return d;
    }

    // ---------- búsquedas con su error ----------

    private Manguera mangueraDe(Surtidor surtidor, Integer mangueraId) {
        return mangueras.findById(mangueraId)
                .filter(m -> m.getSurtidor().getId().equals(surtidor.getId()))
                .orElseThrow(() -> new RecursoNoEncontradoException(
                        "El surtidor " + surtidor.getCodigo() + " no tiene la manguera " + mangueraId));
    }

    private Isla isla(Short id) {
        return islas.findById(id).orElseThrow(() -> new RecursoNoEncontradoException("No existe la isla " + id));
    }

    /** El surtidor debe existir y pertenecer a la isla de la ruta. */
    private Surtidor surtidorDe(Short islaId, Integer surtidorId) {
        isla(islaId);
        return surtidores.findById(surtidorId)
                .filter(s -> s.getIsla().getId().equals(islaId))
                .orElseThrow(() -> new RecursoNoEncontradoException(
                        "La isla " + islaId + " no tiene el surtidor " + surtidorId));
    }

    /** Una manguera solo puede conectarse a un tanque activo de la misma estación que su surtidor. */
    /** Ramal de la estación del surtidor, activo, de tanque activo y sin otra manguera activa (salvo «propia»). */
    private Ramal ramalLibre(Surtidor surtidor, Integer ramalId, Manguera propia) {
        Ramal ramal = ramales.findById(ramalId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el ramal " + ramalId));
        Estacion estacion = surtidor.getIsla().getEstacion();
        if (!ramal.getEstacionId().equals(estacion.getId())) {
            throw new ReglaDeNegocioException("El ramal " + ramal.getCodigo() + " no es de la estación "
                    + estacion.getCodigo());
        }
        if (!ramal.estaActivo()) {
            throw new ReglaDeNegocioException("El ramal " + ramal.getCodigo() + " está retirado");
        }
        if (!ramal.getTanque().estaActivo()) {
            throw new ReglaDeNegocioException("El tanque " + ramal.getTanque().getCodigo() + " está inactivo");
        }
        mangueras.findFirstByRamalIdAndActivoTrue(ramalId).filter(otra -> otra != propia).ifPresent(otra -> {
            throw new DatoDuplicadoException("El ramal " + ramal.getCodigo() + " ya alimenta la manguera "
                    + otra.getCodigo());
        });
        return ramal;
    }

    /** Guarda y escribe ya: si otra petición tomó el ramal a la vez, el índice manguera_ramal_activa responde. */
    private Manguera guardar(Manguera manguera, Ramal ramal) {
        try {
            return mangueras.saveAndFlush(manguera);
        } catch (DataIntegrityViolationException e) {
            // Solo el índice de ramal activo dice «ocupado»; otra violación sigue al manejador general.
            if (!String.valueOf(e.getMostSpecificCause().getMessage()).contains("manguera_ramal_activa")) {
                throw e;
            }
            throw new DatoDuplicadoException("El ramal " + ramal.getCodigo() + " ya alimenta otra manguera");
        }
    }

    private static String normalizar(String codigo) {
        return codigo.trim().toUpperCase();
    }
}

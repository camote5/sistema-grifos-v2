package pe.edu.tecsup.grifo.isla;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
import pe.edu.tecsup.grifo.isla.dto.Solicitudes.SurtidorRequest;
import pe.edu.tecsup.grifo.tanque.Tanque;
import pe.edu.tecsup.grifo.tanque.TanqueRepository;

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
    private final TanqueRepository tanques;
    private final EstacionService estaciones;
    private final Correcciones correcciones;
    private final HistorialConfiguracion historial;
    private final JdbcTemplate jdbc;

    public IslaService(IslaRepository islas, SurtidorRepository surtidores, MangueraRepository mangueras,
            TanqueRepository tanques, EstacionService estaciones, Correcciones correcciones,
            HistorialConfiguracion historial, JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.estaciones = estaciones;
        this.correcciones = correcciones;
        this.historial = historial;
        this.islas = islas;
        this.surtidores = surtidores;
        this.mangueras = mangueras;
        this.tanques = tanques;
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
            jdbc.update("DELETE FROM surtidor WHERE isla_id = ?", id);
            historial.registrar(usuarioId, ISLA, id, HistorialConfiguracion.ELIMINAR,
                    "Isla " + isla.getCodigo() + " eliminada con sus terminales", datos(isla), null);
            islas.delete(isla);
            return;
        }
        correcciones.puedeEliminarIsla(id, "La isla " + isla.getCodigo(), isla.getCreadoEn());
        historial.registrar(usuarioId, ISLA, id, HistorialConfiguracion.ELIMINAR,
                "Isla " + isla.getCodigo() + " eliminada", datos(isla), null);
        jdbc.update("DELETE FROM surtidor WHERE isla_id = ?", id);
        islas.delete(isla);
    }

    @Transactional
    public IslaResponse crearSurtidor(Short islaId, SurtidorRequest solicitud, Integer usuarioId) {
        Isla isla = isla(islaId);
        String codigo = normalizar(solicitud.codigo());
        if (surtidores.existsByIslaEstacionIdAndCodigo(isla.getEstacion().getId(), codigo)) {
            throw new DatoDuplicadoException("La estación " + isla.getEstacion().getCodigo()
                    + " ya tiene un surtidor con el código " + codigo);
        }
        short numero = (short) (isla.getSurtidores().stream().mapToInt(Surtidor::getNumero).max().orElse(0) + 1);
        Surtidor surtidor = surtidores.save(new Surtidor(isla, numero));
        isla.agregar(surtidor);
        historial.registrar(usuarioId, SURTIDOR, surtidor.getId(), HistorialConfiguracion.CREAR,
                "Surtidor " + codigo + " registrado en la isla " + isla.getCodigo(), null, datos(surtidor));
        return IslaResponse.de(isla);
    }

    /** Activar o desactivar, siempre. El código solo al corregir un error de registro (4.11). */
    @Transactional
    public IslaResponse actualizarSurtidor(Short islaId, Integer surtidorId, SurtidorActualizacion cambios,
            Integer usuarioId) {
        Surtidor surtidor = surtidorDe(islaId, surtidorId);
        Map<String, Object> antes = datos(surtidor);
        String codigo = cambios.codigo() == null ? surtidor.getCodigo() : normalizar(cambios.codigo());
        if (!codigo.equals(surtidor.getCodigo())) {
            correcciones.puedeModificarSurtidor(surtidorId, "El surtidor " + surtidor.getCodigo(),
                    surtidor.getCreadoEn());
            if (surtidores.existsByIslaEstacionIdAndCodigo(surtidor.getIsla().getEstacion().getId(), codigo)) {
                throw new DatoDuplicadoException("La estación " + surtidor.getIsla().getEstacion().getCodigo()
                        + " ya tiene un surtidor con el código " + codigo);
            }
            surtidor.corregir(codigo);
        }
        surtidor.cambiarActivo(cambios.activo());
        historial.registrarSiCambio(usuarioId, SURTIDOR, surtidorId, "Surtidor " + codigo + " modificado", antes,
                datos(surtidor));
        return IslaResponse.de(isla(islaId));
    }

    /** Solo un surtidor recién registrado, sin movimientos y sin mangueras (4.11). */
    @Transactional
    public IslaResponse eliminarSurtidor(Short islaId, Integer surtidorId, Integer usuarioId) {
        Surtidor surtidor = surtidorDe(islaId, surtidorId);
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
        if (mangueras.existsBySurtidorIdAndNumero(surtidorId, solicitud.numero())) {
            throw new DatoDuplicadoException("El surtidor " + surtidor.getCodigo()
                    + " ya tiene la manguera " + solicitud.numero());
        }
        if (surtidor != null) {
            throw new ReglaDeNegocioException("Pendiente: la manguera se conecta a un ramal (Task 3)");
        }
        Manguera manguera = null;
        surtidor.agregar(manguera);
        historial.registrar(usuarioId, MANGUERA, manguera.getId(), HistorialConfiguracion.CREAR,
                "Manguera " + solicitud.numero() + " registrada en el surtidor " + surtidor.getCodigo(), null,
                datos(manguera));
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
        Short numero = cambios.numero() == null ? manguera.getNumero() : cambios.numero();
        Tanque tanque = manguera.getTanque().getId().equals(cambios.tanqueId()) ? manguera.getTanque()
                : tanqueDe(surtidor, cambios.tanqueId());
        if (!numero.equals(manguera.getNumero()) || tanque != manguera.getTanque()) {
            correcciones.puedeModificarManguera(mangueraId, "La manguera " + manguera.getNumero(),
                    manguera.getCreadoEn());
            if (!numero.equals(manguera.getNumero()) && mangueras.existsBySurtidorIdAndNumero(surtidorId, numero)) {
                throw new DatoDuplicadoException("El surtidor " + surtidor.getCodigo() + " ya tiene la manguera "
                        + numero);
            }
            manguera.corregir(numero);
        }
        manguera.actualizar(tanque, cambios.activo());
        historial.registrarSiCambio(usuarioId, MANGUERA, mangueraId, "Manguera " + numero + " del surtidor "
                + surtidor.getCodigo() + " modificada", antes, datos(manguera));
        return IslaResponse.de(surtidor.getIsla());
    }

    /** Solo una manguera recién registrada y sin despachos ni lecturas (4.11). */
    @Transactional
    public IslaResponse eliminarManguera(Short islaId, Integer surtidorId, Integer mangueraId, Integer usuarioId) {
        Surtidor surtidor = surtidorDe(islaId, surtidorId);
        Manguera manguera = mangueraDe(surtidor, mangueraId);
        correcciones.puedeEliminarManguera(mangueraId, "La manguera " + manguera.getNumero(), manguera.getCreadoEn());
        historial.registrar(usuarioId, MANGUERA, mangueraId, HistorialConfiguracion.ELIMINAR, "Manguera "
                + manguera.getNumero() + " del surtidor " + surtidor.getCodigo() + " eliminada", datos(manguera), null);
        surtidor.getMangueras().remove(manguera);
        mangueras.delete(manguera);
        return IslaResponse.de(surtidor.getIsla());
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
        d.put("numero", m.getNumero());
        d.put("tanque", m.getTanque().getCodigo());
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
    private Tanque tanqueDe(Surtidor surtidor, Integer tanqueId) {
        Tanque tanque = tanques.findById(tanqueId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el tanque " + tanqueId));
        if (!tanque.estaActivo()) {
            throw new ReglaDeNegocioException("El tanque " + tanque.getCodigo() + " está inactivo");
        }
        Estacion estacion = surtidor.getIsla().getEstacion();
        if (!tanque.getEstacion().getId().equals(estacion.getId())) {
            throw new ReglaDeNegocioException("El tanque " + tanque.getCodigo() + " no es de la estación "
                    + estacion.getCodigo());
        }
        return tanque;
    }

    private static String normalizar(String codigo) {
        return codigo.trim().toUpperCase();
    }
}

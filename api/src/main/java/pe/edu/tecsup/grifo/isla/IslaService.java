package pe.edu.tecsup.grifo.isla;

import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.estacion.Estacion;
import pe.edu.tecsup.grifo.estacion.EstacionService;
import pe.edu.tecsup.grifo.isla.dto.IslaResponse;
import pe.edu.tecsup.grifo.isla.dto.Solicitudes.IslaActualizacion;
import pe.edu.tecsup.grifo.isla.dto.Solicitudes.IslaRequest;
import pe.edu.tecsup.grifo.isla.dto.Solicitudes.MangueraActualizacion;
import pe.edu.tecsup.grifo.isla.dto.Solicitudes.MangueraRequest;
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

    private final IslaRepository islas;
    private final SurtidorRepository surtidores;
    private final MangueraRepository mangueras;
    private final TanqueRepository tanques;
    private final EstacionService estaciones;

    public IslaService(IslaRepository islas, SurtidorRepository surtidores, MangueraRepository mangueras,
            TanqueRepository tanques, EstacionService estaciones) {
        this.estaciones = estaciones;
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

    @Transactional
    public IslaResponse crearIsla(IslaRequest solicitud) {
        Estacion estacion = estaciones.activa(solicitud.estacionId());
        String codigo = normalizar(solicitud.codigo());
        if (islas.existsByEstacionIdAndCodigo(estacion.getId(), codigo)) {
            throw new DatoDuplicadoException("La estación " + estacion.getCodigo() + " ya tiene una isla con el código "
                    + codigo);
        }
        return IslaResponse.de(islas.save(new Isla(estacion, codigo, solicitud.nombre().trim())));
    }

    @Transactional
    public IslaResponse actualizarIsla(Short id, IslaActualizacion cambios) {
        Isla isla = isla(id);
        isla.actualizar(cambios.nombre().trim(), cambios.activo());
        return IslaResponse.de(isla);
    }

    @Transactional
    public IslaResponse crearSurtidor(Short islaId, SurtidorRequest solicitud) {
        Isla isla = isla(islaId);
        String codigo = normalizar(solicitud.codigo());
        if (surtidores.existsByIslaEstacionIdAndCodigo(isla.getEstacion().getId(), codigo)) {
            throw new DatoDuplicadoException("La estación " + isla.getEstacion().getCodigo()
                    + " ya tiene un surtidor con el código " + codigo);
        }
        isla.agregar(surtidores.save(new Surtidor(isla, codigo)));
        return IslaResponse.de(isla);
    }

    @Transactional
    public IslaResponse cambiarActivoSurtidor(Short islaId, Integer surtidorId, boolean activo) {
        surtidorDe(islaId, surtidorId).cambiarActivo(activo);
        return IslaResponse.de(isla(islaId));
    }

    @Transactional
    public IslaResponse crearManguera(Short islaId, Integer surtidorId, MangueraRequest solicitud) {
        Surtidor surtidor = surtidorDe(islaId, surtidorId);
        if (mangueras.existsBySurtidorIdAndNumero(surtidorId, solicitud.numero())) {
            throw new DatoDuplicadoException("El surtidor " + surtidor.getCodigo()
                    + " ya tiene la manguera " + solicitud.numero());
        }
        surtidor.agregar(mangueras.save(new Manguera(surtidor, tanqueDe(surtidor, solicitud.tanqueId()),
                solicitud.numero())));
        return IslaResponse.de(surtidor.getIsla());
    }

    @Transactional
    public IslaResponse actualizarManguera(Short islaId, Integer surtidorId, Integer mangueraId,
            MangueraActualizacion cambios) {
        Surtidor surtidor = surtidorDe(islaId, surtidorId);
        Manguera manguera = mangueras.findById(mangueraId)
                .filter(m -> m.getSurtidor().getId().equals(surtidor.getId()))
                .orElseThrow(() -> new RecursoNoEncontradoException(
                        "El surtidor " + surtidor.getCodigo() + " no tiene la manguera " + mangueraId));
        manguera.actualizar(tanqueDe(surtidor, cambios.tanqueId()), cambios.activo());
        return IslaResponse.de(surtidor.getIsla());
    }

    // ---------- búsquedas con su error ----------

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

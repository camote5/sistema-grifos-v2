package pe.edu.tecsup.grifo.estacion;

import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.comun.Ruc;
import pe.edu.tecsup.grifo.estacion.dto.EstacionDtos.EmpresaRequest;
import pe.edu.tecsup.grifo.estacion.dto.EstacionDtos.EmpresaResponse;
import pe.edu.tecsup.grifo.estacion.dto.EstacionDtos.EstacionActualizacion;
import pe.edu.tecsup.grifo.estacion.dto.EstacionDtos.EstacionRequest;
import pe.edu.tecsup.grifo.estacion.dto.EstacionDtos.EstacionResponse;

/** Estaciones de la empresa y los datos de la empresa como emisor (v2). */
@Service
public class EstacionService {

    private final EstacionRepository estaciones;
    private final EmpresaRepository empresas;

    public EstacionService(EstacionRepository estaciones, EmpresaRepository empresas) {
        this.estaciones = estaciones;
        this.empresas = empresas;
    }

    @Transactional(readOnly = true)
    public List<EstacionResponse> listar(boolean soloActivas) {
        return estaciones.findAll().stream()
                .filter(e -> !soloActivas || e.estaActiva())
                .sorted(Comparator.comparing(Estacion::getCodigo))
                .map(EstacionResponse::de)
                .toList();
    }

    @Transactional(readOnly = true)
    public EstacionResponse buscar(Short id) {
        return EstacionResponse.de(obtener(id));
    }

    @Transactional
    public EstacionResponse crear(EstacionRequest solicitud) {
        String codigo = solicitud.codigo().trim().toUpperCase();
        if (estaciones.existsByCodigo(codigo)) {
            throw new DatoDuplicadoException("Ya existe una estación con el código " + codigo);
        }
        if (estaciones.existsByCodigoSunat(solicitud.codigoSunat())) {
            throw new DatoDuplicadoException("Otra estación ya usa el código de establecimiento SUNAT "
                    + solicitud.codigoSunat());
        }
        return EstacionResponse.de(estaciones.save(new Estacion(codigo, solicitud.nombre().trim(),
                solicitud.direccion().trim(), solicitud.codigoSunat())));
    }

    @Transactional
    public EstacionResponse actualizar(Short id, EstacionActualizacion cambios) {
        Estacion estacion = obtener(id);
        estacion.actualizar(cambios.nombre().trim(), cambios.direccion().trim(), cambios.activo());
        return EstacionResponse.de(estacion);
    }

    /** La estación debe existir y estar activa para registrarle islas, tanques o terminales. */
    @Transactional(readOnly = true)
    public Estacion activa(Short id) {
        Estacion estacion = obtener(id);
        if (!estacion.estaActiva()) {
            throw new ReglaDeNegocioException("La estación " + estacion.getCodigo() + " está inactiva");
        }
        return estacion;
    }

    @Transactional(readOnly = true)
    public EmpresaResponse empresa() {
        return EmpresaResponse.de(empresas.unica().orElseThrow(() -> new RecursoNoEncontradoException(
                "Aún no se registraron los datos de la empresa")));
    }

    @Transactional
    public EmpresaResponse guardarEmpresa(EmpresaRequest datos) {
        if (!Ruc.esValido(datos.ruc())) {
            throw new ReglaDeNegocioException("El RUC " + datos.ruc() + " no es válido");
        }
        String comercial = datos.nombreComercial() == null || datos.nombreComercial().isBlank() ? null
                : datos.nombreComercial().trim();
        Empresa empresa = empresas.unica().orElse(null);
        if (empresa == null) {
            empresa = empresas.save(new Empresa(datos.ruc(), datos.razonSocial().trim(), comercial,
                    datos.direccionFiscal().trim(), datos.ubigeo()));
        } else {
            empresa.actualizar(datos.ruc(), datos.razonSocial().trim(), comercial, datos.direccionFiscal().trim(),
                    datos.ubigeo());
        }
        return EmpresaResponse.de(empresa);
    }

    private Estacion obtener(Short id) {
        return estaciones.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la estación " + id));
    }
}

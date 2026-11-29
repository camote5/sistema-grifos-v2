package pe.edu.tecsup.grifo.estacion;

import java.util.Comparator;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.aviso.EventosDeOperacion;
import pe.edu.tecsup.grifo.comun.OperacionBloqueadaException;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.comun.Ruc;
import pe.edu.tecsup.grifo.estacion.dto.EstacionDtos.EmpresaRequest;
import pe.edu.tecsup.grifo.estacion.dto.EstacionDtos.EmpresaResponse;
import pe.edu.tecsup.grifo.estacion.dto.EstacionDtos.EstacionActualizacion;
import pe.edu.tecsup.grifo.estacion.dto.EstacionDtos.EstacionRequest;
import pe.edu.tecsup.grifo.estacion.dto.EstacionDtos.EstacionResponse;
import pe.edu.tecsup.grifo.novedad.HechosParaNovedad;

/** Estaciones de la empresa y los datos de la empresa como emisor (v2). */
@Service
public class EstacionService {

    private final EstacionRepository estaciones;
    private final EmpresaRepository empresas;
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher eventos;
    private final ModoCelda celda;

    public EstacionService(EstacionRepository estaciones, EmpresaRepository empresas, JdbcTemplate jdbc,
            ApplicationEventPublisher eventos, ModoCelda celda) {
        this.celda = celda;
        this.estaciones = estaciones;
        this.empresas = empresas;
        this.jdbc = jdbc;
        this.eventos = eventos;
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
        if (celda.activo()) {
            throw new OperacionBloqueadaException("Esta instalación es de una sola sede (" + celda.codigo()
                    + "): no admite más estaciones");
        }
        String codigo = solicitud.codigo().trim().toUpperCase();
        if (estaciones.existsByCodigo(codigo)) {
            throw new DatoDuplicadoException("Ya existe una estación con el código " + codigo);
        }
        if (estaciones.existsByCodigoSunat(solicitud.codigoSunat())) {
            throw new DatoDuplicadoException("Otra estación ya usa el código de establecimiento SUNAT "
                    + solicitud.codigoSunat());
        }
        Estacion estacion = estaciones.save(new Estacion(codigo, solicitud.nombre().trim(),
                solicitud.direccion().trim(), solicitud.codigoSunat()));
        crearSeries(estacion);
        // Sus islas numeradas, cada una con sus dos terminales (V14, docs/v2/backend.md 4.1).
        short islas = solicitud.cantidadIslas() == null ? 6 : solicitud.cantidadIslas();
        jdbc.queryForList("SELECT asegurar_islas(?::smallint, ?::smallint)", estacion.getId(), islas);
        return EstacionResponse.de(estacion);
    }

    /**
     * Cada estación nace con sus cuatro series: factura F00n, boleta B00n y sus notas de crédito
     * FC0n y BC0n, con el primer n libre en toda la empresa (SUNAT no admite series repetidas).
     */
    private void crearSeries(Estacion estacion) {
        int n = 1;
        while (n < 100 && (jdbc.queryForObject("SELECT count(*) FROM serie_comprobante WHERE serie IN (?, ?, ?, ?)",
                Integer.class, String.format("F%03d", n), String.format("B%03d", n), String.format("FC%02d", n),
                String.format("BC%02d", n)) > 0)) {
            n++;
        }
        if (n == 100) {
            throw new ReglaDeNegocioException("No quedan series libres para la estación " + estacion.getCodigo());
        }
        String[][] series = {{"01", String.format("F%03d", n)}, {"03", String.format("B%03d", n)},
                {"07", String.format("FC%02d", n)}, {"07", String.format("BC%02d", n)}};
        for (String[] serie : series) {
            jdbc.update("INSERT INTO serie_comprobante (estacion_id, tipo, serie) VALUES (?, ?, ?)", estacion.getId(),
                    serie[0], serie[1]);
        }
    }

    @Transactional
    public EstacionResponse actualizar(Short id, EstacionActualizacion cambios) {
        Estacion estacion = obtener(id);
        estacion.actualizar(cambios.nombre().trim(), cambios.direccion().trim(), cambios.activo());
        return EstacionResponse.de(estacion);
    }

    /** Bloqueo remoto de emergencia (dueño o administrador). Bloquear exige un motivo. */
    @Transactional
    public EstacionResponse cambiarBloqueo(Short id, boolean bloquear, String motivo, Integer usuarioId) {
        Estacion estacion = obtener(id);
        if (bloquear) {
            if (motivo == null || motivo.isBlank()) {
                throw new ReglaDeNegocioException("Indica el motivo del bloqueo");
            }
            estacion.bloquear(motivo.trim(), usuarioId, Fechas.ahora());
        } else {
            estacion.desbloquear();
        }
        eventos.publishEvent(new EventosDeOperacion.EstacionBloqueada(estacion.getId(), estacion.estaBloqueada(),
                estacion.getBloqueoMotivo()));
        eventos.publishEvent(new HechosParaNovedad.BloqueoCambiado(estacion.getId(), estacion.estaBloqueada(),
                estacion.getBloqueoMotivo(), usuarioId));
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

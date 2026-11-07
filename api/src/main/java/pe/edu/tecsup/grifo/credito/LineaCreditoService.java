package pe.edu.tecsup.grifo.credito;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.cliente.Cliente;
import pe.edu.tecsup.grifo.cliente.ClienteRepository;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.HistorialResponse;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.LineaRequest;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.LineaResponse;

/**
 * Estado y límite de las líneas de crédito, y el corte mensual: al terminar el día 1 se suspende, por el
 * sistema, toda línea activa que deba algo de meses anteriores. El corte de un mes corre una sola vez.
 */
@Service
public class LineaCreditoService {

    private final ClienteRepository clientes;
    private final HistorialLineaRepository historial;
    private final CorteCreditoRepository cortes;
    private final EstadosDeLinea estados;

    public LineaCreditoService(ClienteRepository clientes, HistorialLineaRepository historial,
            CorteCreditoRepository cortes, EstadosDeLinea estados) {
        this.clientes = clientes;
        this.historial = historial;
        this.cortes = cortes;
        this.estados = estados;
    }

    @Transactional(readOnly = true)
    public LineaResponse linea(Integer clienteId) {
        return respuesta(clientes.findById(clienteId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el cliente " + clienteId)));
    }

    /** Suspender, deshabilitar, reactivar o cambiar el límite: siempre con motivo y quién lo hizo. */
    @Transactional
    public LineaResponse cambiar(Integer clienteId, LineaRequest datos, Sesion sesion) {
        Cliente cliente = clientes.paraActualizar(clienteId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el cliente " + clienteId));
        if (datos.estado() == null && datos.limite() == null) {
            throw new ReglaDeNegocioException("Indica el estado o el límite que cambia");
        }
        OffsetDateTime ahora = Fechas.ahora();
        String motivo = datos.motivo().trim();
        if (datos.limite() != null && datos.limite().compareTo(cliente.getLimiteCredito()) != 0) {
            historial.save(new HistorialLinea(cliente, null, null, cliente.getLimiteCredito(), datos.limite().setScale(2),
                    motivo, sesion.usuarioId(), ahora));
            cliente.cambiarLimite(datos.limite().setScale(2));
        }
        if (datos.estado() != null && !datos.estado().equals(cliente.getEstadoLinea())) {
            estados.cambiar(cliente, datos.estado(), motivo, sesion.usuarioId(), false, ahora);
        }
        historial.flush();
        return respuesta(cliente);
    }

    /**
     * El corte del mes de {@code hoy}: corre desde el día 2 (al terminar el día 1) y una sola vez por mes.
     * Devuelve cuántas líneas suspendió.
     */
    @Transactional
    public int ejecutarCorte(LocalDate hoy) {
        LocalDate mes = hoy.withDayOfMonth(1);
        if (hoy.getDayOfMonth() < 2 || cortes.existsById(mes)) {
            return 0;
        }
        OffsetDateTime ahora = Fechas.ahora();
        int suspendidas = 0;
        // Solo ids: si la entidad se cargara antes del bloqueo, Hibernate la reusaría con el saldo de antes de
        // una venta que confirmó mientras se esperaba, y al suspender lo escribiría encima.
        for (Integer id : clientes.idsConLineaActiva()) {
            Cliente bloqueado = clientes.paraActualizar(id).orElseThrow();
            if (!bloqueado.estaActivo() || !Cliente.LINEA_ACTIVA.equals(bloqueado.getEstadoLinea())) {
                continue;
            }
            if (estados.suspenderSiDebe(bloqueado, hoy, ahora)) {
                suspendidas++;
            }
        }
        cortes.save(new CorteCredito(mes, ahora));
        return suspendidas;
    }

    private LineaResponse respuesta(Cliente c) {
        return new LineaResponse(c.getLimiteCredito(), c.getSaldoPendiente(), CuentaCreditoService.disponible(c),
                c.getEstadoLinea(), c.getEstadoMotivo(), c.isEstadoPorSistema(), Fechas.enPeru(c.getEstadoDesde()),
                historial.deCliente(c.getId()).stream().map(h -> new HistorialResponse(h.getEstadoAnterior(),
                        h.getEstadoNuevo(), h.getLimiteAnterior(), h.getLimiteNuevo(), h.getMotivo(), h.getPor() == null,
                        h.getPor(), Fechas.enPeru(h.getEn()))).toList());
    }
}

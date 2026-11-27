package pe.edu.tecsup.grifo.jornada;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.jornada.dto.PersonalDtos.ContratoConResumen;
import pe.edu.tecsup.grifo.jornada.dto.PersonalDtos.HistorialLaboralResponse;
import pe.edu.tecsup.grifo.jornada.dto.PersonalDtos.ResumenDeTrabajador;
import pe.edu.tecsup.grifo.trabajador.Contrato;
import pe.edu.tecsup.grifo.trabajador.ContratoService;
import pe.edu.tecsup.grifo.trabajador.Trabajador;
import pe.edu.tecsup.grifo.trabajador.TrabajadorRepository;
import pe.edu.tecsup.grifo.trabajador.dto.ContratoDtos.ContratoResponse;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Historial laboral de un trabajador (4.24): desde su ingreso hasta el fin de su contrato vigente o hasta hoy, lo que
 * llegue antes, y contrato por contrato. Días programados, trabajados y faltados con las reglas del resumen (4.14).
 */
@Service
public class HistorialLaboral {

    private final TrabajadorRepository trabajadores;
    private final UsuarioRepository usuarios;
    private final ContratoService contratos;
    private final ResumenDePersonal resumenes;

    public HistorialLaboral(TrabajadorRepository trabajadores, UsuarioRepository usuarios, ContratoService contratos,
            ResumenDePersonal resumenes) {
        this.trabajadores = trabajadores;
        this.usuarios = usuarios;
        this.contratos = contratos;
        this.resumenes = resumenes;
    }

    @Transactional(readOnly = true)
    public HistorialLaboralResponse de(Integer trabajadorId) {
        Trabajador t = trabajadores.findById(trabajadorId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el trabajador " + trabajadorId));
        String usuario = usuarios.findByTrabajadorId(trabajadorId).map(Usuario::getUsername).orElse(null);
        LocalDate hoy = LocalDate.now(Fechas.ZONA);
        List<Contrato> lista = contratos.de(trabajadorId);
        ContratoResponse vigente = lista.stream().filter(c -> "VIGENTE".equals(c.estadoEn(hoy))).findFirst()
                .map(ContratoResponse::de).orElse(null);
        LocalDate desde = t.getFechaIngreso();
        // Sin contrato vigente, el seguimiento llega hasta el último día de su último contrato (si ya pasó).
        LocalDate hasta = vigente != null || lista.isEmpty() ? hoy
                : lista.stream().map(c -> c.finEfectivo() == null ? hoy : c.finEfectivo()).max(LocalDate::compareTo)
                        .filter(fin -> fin.isBefore(hoy)).orElse(hoy);
        int dias = hasta.isBefore(desde) ? 0 : (int) ChronoUnit.DAYS.between(desde, hasta) + 1;
        ResumenDeTrabajador total = resumenes.resumenDe(trabajadorId, t.nombreCompleto(), t.getDni(), usuario, desde, hasta);
        List<ContratoConResumen> porContrato = new ArrayList<>();
        for (Contrato c : lista) {
            LocalDate fin = c.finEfectivo() == null || c.finEfectivo().isAfter(hoy) ? hoy : c.finEfectivo();
            ResumenDeTrabajador resumen = c.getFechaInicio().isAfter(hoy) ? null
                    : resumenes.resumenDe(trabajadorId, t.nombreCompleto(), t.getDni(), usuario, c.getFechaInicio(), fin);
            porContrato.add(new ContratoConResumen(ContratoResponse.de(c), resumen));
        }
        return new HistorialLaboralResponse(trabajadorId, t.nombreCompleto(), t.getFechaIngreso(), desde, hasta, dias,
                vigente, total, porContrato);
    }
}

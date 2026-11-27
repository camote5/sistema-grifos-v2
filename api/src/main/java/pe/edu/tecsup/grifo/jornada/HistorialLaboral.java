package pe.edu.tecsup.grifo.jornada;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.jornada.dto.PersonalDtos.ContratoConResumen;
import pe.edu.tecsup.grifo.jornada.dto.PersonalDtos.HistorialLaboralResponse;
import pe.edu.tecsup.grifo.jornada.dto.PersonalDtos.ResumenDeTrabajador;
import pe.edu.tecsup.grifo.jornada.dto.PersonalDtos.Tramo;
import pe.edu.tecsup.grifo.trabajador.Contrato;
import pe.edu.tecsup.grifo.trabajador.ContratoService;
import pe.edu.tecsup.grifo.trabajador.Trabajador;
import pe.edu.tecsup.grifo.trabajador.TrabajadorRepository;
import pe.edu.tecsup.grifo.trabajador.dto.ContratoDtos.ContratoResponse;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Historial laboral de un trabajador (4.24). Cuenta solo los días con vínculo: los de cada contrato (los anulados no
 * cuentan) y, si su fecha de ingreso es anterior a su primer contrato registrado, ese tramo (los trabajadores que ya
 * estaban cuando se empezaron a registrar contratos). Los huecos entre contratos no cuentan y se informan. Días
 * programados, trabajados y faltados con las reglas del resumen (4.14), sin su límite de 93 días.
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
        List<Contrato> lista = contratos.de(trabajadorId);   // del más reciente al más antiguo, sin anulados
        ContratoResponse vigente = lista.stream().filter(c -> "VIGENTE".equals(c.estadoEn(hoy))).findFirst()
                .map(ContratoResponse::de).orElse(null);
        LocalDate ingreso = t.getFechaIngreso();

        List<ResumenDeTrabajador> partes = new ArrayList<>();
        List<ContratoConResumen> porContrato = new ArrayList<>();
        List<Tramo> conVinculo = new ArrayList<>();
        for (Contrato c : lista) {
            if (c.getFechaInicio().isAfter(hoy)) {
                porContrato.add(new ContratoConResumen(ContratoResponse.de(c), null));
                continue;
            }
            LocalDate fin = c.finEfectivo() == null || c.finEfectivo().isAfter(hoy) ? hoy : c.finEfectivo();
            ResumenDeTrabajador resumen = resumenes.resumenDe(trabajadorId, t.nombreCompleto(), t.getDni(), usuario,
                    c.getFechaInicio(), fin);
            partes.add(resumen);
            porContrato.add(new ContratoConResumen(ContratoResponse.de(c), resumen));
            conVinculo.add(tramo(c.getFechaInicio(), fin));
        }
        conVinculo.sort(Comparator.comparing(Tramo::desde));

        Tramo antes = null;
        LocalDate primero = conVinculo.isEmpty() ? null : conVinculo.get(0).desde();
        LocalDate tope = primero == null ? hoy : primero.minusDays(1);
        if (lista.isEmpty() || (primero != null && ingreso.isBefore(primero))) {
            // Sin contratos registrados, todo desde su ingreso; con contratos, lo anterior al primero.
            LocalDate hastaAntes = lista.isEmpty() ? hoy : tope;
            if (!hastaAntes.isBefore(ingreso)) {
                antes = tramo(ingreso, hastaAntes);
                partes.add(resumenes.resumenDe(trabajadorId, t.nombreCompleto(), t.getDni(), usuario, ingreso, hastaAntes));
            }
        }
        List<Tramo> huecos = new ArrayList<>();
        for (int i = 1; i < conVinculo.size(); i++) {
            LocalDate desde = conVinculo.get(i - 1).hasta().plusDays(1);
            LocalDate hasta = conVinculo.get(i).desde().minusDays(1);
            if (!hasta.isBefore(desde)) {
                huecos.add(tramo(desde, hasta));
            }
        }
        int dias = conVinculo.stream().mapToInt(Tramo::dias).sum() + (antes == null ? 0 : antes.dias());
        LocalDate desde = antes != null ? antes.desde() : primero != null ? primero : ingreso;
        LocalDate hasta = conVinculo.isEmpty() ? (antes != null ? antes.hasta() : hoy)
                : conVinculo.get(conVinculo.size() - 1).hasta();
        ResumenDeTrabajador total = ResumenDePersonal.sumar(trabajadorId, t.nombreCompleto(), t.getDni(), usuario, partes);
        return new HistorialLaboralResponse(trabajadorId, t.nombreCompleto(), ingreso, desde, hasta, dias, vigente, total,
                porContrato, lista.isEmpty() ? null : antes, huecos);
    }

    private static Tramo tramo(LocalDate desde, LocalDate hasta) {
        return new Tramo(desde, hasta, (int) ChronoUnit.DAYS.between(desde, hasta) + 1);
    }
}

package com.tecsup.grifo.movil.ui.ventas

import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.remoto.dto.ResumenEjecutivoDto
import com.tecsup.grifo.movil.datos.remoto.dto.VentaRecienteDto
import com.tecsup.grifo.movil.ui.componentes.IndicadoresDeHoy
import com.tecsup.grifo.movil.ui.componentes.SedeOpcion
import com.tecsup.grifo.movil.ui.componentes.indicadoresDe
import java.math.BigDecimal
import java.math.RoundingMode

/** Una sede en el gráfico: su venta de hoy (monto de la API) y el ancho de su barra respecto a la mayor. */
data class BarraDeSede(val codigo: String, val nombre: String, val total: BigDecimal, val proporcion: Float)

/**
 * Un medio de pago: su monto (de la API), su porcentaje del total pagado y la proporción de su tramo. El porcentaje
 * y la proporción son solo de dibujo y lectura: no son montos.
 */
data class MedioDePagoVista(val medio: String, val monto: BigDecimal, val porcentaje: Int, val proporcion: Float)

data class VentasUiState(
    val cargando: Boolean = true,
    val actualizando: Boolean = false,
    val resumen: ResumenEjecutivoDto? = null,
    val error: ErrorCarga? = null,
    /** La sede elegida; null es "Todas". */
    val sedeId: Int? = null,
) {
    val sedes: List<SedeOpcion> get() = resumen?.detalle.orEmpty().map { SedeOpcion(it.estacionId, it.codigo) }

    private val sede get() = resumen?.detalle.orEmpty().firstOrNull { it.estacionId == sedeId }

    val indicadores: IndicadoresDeHoy? get() = indicadoresDe(resumen, sedeId)

    val barrasPorSede: List<BarraDeSede>
        get() {
            val detalle = resumen?.detalle.orEmpty()
            val mayor = detalle.maxOfOrNull { it.hoy.total } ?: return emptyList()
            return detalle.map { BarraDeSede(it.codigo, it.nombre, it.hoy.total, proporcionDe(it.hoy.total, mayor)) }
        }

    val mediosDePago: List<MedioDePagoVista>
        get() {
            val montos = sede?.hoy?.porMedioDePago ?: resumen?.porMedioDePago ?: return emptyList()
            return medios(montos)
        }

    /** Las últimas ventas de la sede elegida, o de todas, la más reciente primero. */
    val ultimasVentas: List<Pair<String, VentaRecienteDto>>
        get() = resumen?.detalle.orEmpty().filter { sedeId == null || it.estacionId == sedeId || sede == null }
            .flatMap { e -> e.ultimasVentas.map { e.codigo to it } }
            .sortedByDescending { it.second.fechaHora }

    val sinVentas: Boolean get() = (indicadores?.comprobantes ?: 0L) == 0L && resumen != null

    /** El vacío solo se muestra con datos al día: con la red caída se muestra el aviso de datos viejos. */
    val mostrarVacio: Boolean get() = sinVentas && !datosDesactualizados

    /** Hay datos, pero la última consulta falló: son cifras viejas y la pantalla lo dice. */
    val datosDesactualizados: Boolean get() = resumen != null && error != null
}

/** El ancho de una barra respecto a la mayor, entre 0 y 1. */
fun proporcionDe(monto: BigDecimal, mayor: BigDecimal): Float =
    if (mayor.signum() <= 0) 0f else monto.divide(mayor, 4, RoundingMode.HALF_UP).toFloat().coerceIn(0f, 1f)

private val ORDEN_DE_MEDIOS = listOf("EFECTIVO", "TARJETA", "BILLETERA", "CREDITO", "MIXTO")

/** Los medios con ventas, en un orden fijo; cada porcentaje y proporción es respecto a lo pagado entre todos ellos. */
fun medios(montos: Map<String, BigDecimal>): List<MedioDePagoVista> {
    val conVentas = montos.filterValues { it.signum() > 0 }
    val pagado = conVentas.values.fold(BigDecimal.ZERO, BigDecimal::add)
    if (pagado.signum() <= 0) return emptyList()
    return conVentas.entries
        .sortedBy { ORDEN_DE_MEDIOS.indexOf(it.key).let { i -> if (i < 0) ORDEN_DE_MEDIOS.size else i } }
        .map { (medio, monto) ->
            val parte = monto.divide(pagado, 6, RoundingMode.HALF_UP)
            MedioDePagoVista(medio, monto, parte.movePointRight(2).setScale(0, RoundingMode.HALF_UP).toInt(), parte.toFloat())
        }
}

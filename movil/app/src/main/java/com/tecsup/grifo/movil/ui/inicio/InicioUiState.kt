package com.tecsup.grifo.movil.ui.inicio

import androidx.annotation.StringRes
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.remoto.dto.EstacionEnVivoDto
import com.tecsup.grifo.movil.datos.remoto.dto.PuntoDeSerieDto
import com.tecsup.grifo.movil.datos.remoto.dto.TotalDeDiaDto
import com.tecsup.grifo.movil.datos.remoto.dto.ResumenEjecutivoDto
import com.tecsup.grifo.movil.ui.componentes.IndicadoresDeHoy
import com.tecsup.grifo.movil.ui.componentes.SedeOpcion
import com.tecsup.grifo.movil.ui.componentes.indicadoresDe
import com.tecsup.grifo.movil.ui.ventas.proporcionDe
import java.math.BigDecimal
import java.time.LocalDate

data class FilaDePrecio(val producto: String, val precio: BigDecimal)

/** Un día de «Ventas de la semana»: su monto (suma de las filas de la API) y el alto de su barra respecto al mayor. */
data class DiaDeLaSemana(val fecha: LocalDate, val total: BigDecimal, val proporcion: Float, val esHoy: Boolean)

/** Algo real que atender. Bloqueo lleva a Emergencia; Alertas, al monitor de la estación (o a la lista). */
sealed interface AvisoDeInicio {
    data class Bloqueo(val codigo: String, val motivo: String?) : AvisoDeInicio
    data class Alertas(val cantidad: Long, val estacionId: Int?) : AvisoDeInicio
    /** Alertas ALTA del panorama de precios; llevan al Asistente, donde se ven. */
    data class Precios(val cantidad: Long) : AvisoDeInicio
}

data class InicioUiState(
    val cargando: Boolean = true,
    val actualizando: Boolean = false,
    val nombre: String = "",
    val resumen: ResumenEjecutivoDto? = null,
    val error: ErrorCarga? = null,
    /** La sede elegida; null es "Todas". */
    val sedeId: Int? = null,
    /** Precio de cada combustible por sede (clave: id de la estación). */
    val precios: Map<Int, List<FilaDePrecio>> = emptyMap(),
    val preciosCargando: Boolean = true,
    val preciosError: ErrorCarga? = null,
    /** Cuándo se cargaron los precios que se ven; null si aún no hay. */
    val preciosActualizadoEn: java.time.Instant? = null,
    /** Las filas de la serie de los últimos 7 días de todas las sedes; null si no se pidió o falló. */
    val serieDeLaSemana: List<PuntoDeSerieDto>? = null,
    /** El total de cada día entre todas las sedes, como lo da la API (para «Todas»). */
    val diasDeLaSemana: List<TotalDeDiaDto> = emptyList(),
    val hoy: LocalDate = LocalDate.now(java.time.ZoneId.of("America/Lima")),
    /** Alertas de gravedad ALTA del panorama de precios; 0 si no hay panorama o falló. */
    val alertasDePrecios: Long = 0,
) {

    /**
     * Los últimos 7 días de la sede elegida (o de todas): cada día suma las filas que entrega la API por sede. Null si no
     * hay serie (no se pidió o falló) o la sede no vendió nada: sin datos no hay tarjeta ni barras vacías.
     */
    val ventasDeLaSemana: List<DiaDeLaSemana>?
        get() {
            val filas = serieDeLaSemana ?: return null
            // Con «Todas», el total del día lo da la API; con una sede, su propia fila de la serie. Nada se suma aquí.
            val porDia: Map<LocalDate, BigDecimal> = if (todasLasSedes) diasDeLaSemana.associate { LocalDate.parse(it.fecha) to it.total }
            else filas.filter { it.estacionId == sedeId }.associate { LocalDate.parse(it.fecha) to it.total }
            val dias = (6 downTo 0).map { hoy.minusDays(it.toLong()) }
            // Hoy se toma del indicador en vivo de arriba (también de la API) para que ambos montos coincidan siempre.
            val montos = dias.map { if (it == hoy) indicadores?.total ?: porDia[it] ?: BigDecimal.ZERO else porDia[it] ?: BigDecimal.ZERO }
            val mayor = montos.maxOrNull() ?: return null
            if (mayor.signum() <= 0) return null
            return dias.mapIndexed { i, dia -> DiaDeLaSemana(dia, montos[i], proporcionDe(montos[i], mayor), dia == hoy) }
        }

    val sedes: List<SedeOpcion> get() = resumen?.detalle.orEmpty().map { SedeOpcion(it.estacionId, it.codigo) }

    /** Las estaciones a las que se refieren las cifras: la elegida, o todas si no hay una elegida válida. */
    val estaciones: List<EstacionEnVivoDto>
        get() {
            val todas = resumen?.detalle.orEmpty()
            return todas.filter { it.estacionId == sedeId }.ifEmpty { todas }
        }

    private val todasLasSedes: Boolean get() = resumen?.detalle.orEmpty().none { it.estacionId == sedeId }

    val indicadores: IndicadoresDeHoy? get() = indicadoresDe(resumen, sedeId)

    /** Lo que cuenta la campana: las alertas de las estaciones y las ALTAS de precios. */
    val alertas: Long get() = (resumen?.alertas ?: 0) + alertasDePrecios

    /** La campana solo cuenta alertas de precios: no hay nada que ver en Estaciones, y al tocarla se abre el Asistente. */
    val campanaLlevaAPrecios: Boolean get() = (resumen?.alertas ?: 0) == 0L && alertasDePrecios > 0

    val avisos: List<AvisoDeInicio>
        get() {
            val r = resumen ?: return emptyList()
            val bloqueos = r.detalle.filter { it.bloqueada }.map { AvisoDeInicio.Bloqueo(it.codigo, it.bloqueoMotivo) }
            val conAlertas = r.detalle.filter { it.alertas.isNotEmpty() }
            val alertasAviso = if (r.alertas > 0) listOf(AvisoDeInicio.Alertas(r.alertas, conAlertas.singleOrNull()?.estacionId)) else emptyList()
            val preciosAviso = if (alertasDePrecios > 0) listOf(AvisoDeInicio.Precios(alertasDePrecios)) else emptyList()
            return bloqueos + alertasAviso + preciosAviso
        }

    /** La sede cuyos precios se muestran: la elegida o, con "Todas", la primera. */
    val sedeDePrecios: Int? get() = if (todasLasSedes) resumen?.detalle?.firstOrNull()?.estacionId else sedeId
    val codigoSedeDePrecios: String? get() = resumen?.detalle?.firstOrNull { it.estacionId == sedeDePrecios }?.codigo
    val preciosDeHoy: List<FilaDePrecio> get() = precios[sedeDePrecios].orEmpty()

    /** Hay datos, pero la última consulta falló: son cifras viejas y la pantalla lo dice. */
    val datosDesactualizados: Boolean get() = resumen != null && error != null
}

/** El saludo según la hora local. */
@StringRes
fun saludoDe(hora: Int): Int = when {
    hora < 12 -> R.string.inicio_saludo_dias
    hora < 19 -> R.string.inicio_saludo_tardes
    else -> R.string.inicio_saludo_noches
}

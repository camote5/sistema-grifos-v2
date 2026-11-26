package com.tecsup.grifo.movil.ui.inicio

import androidx.annotation.StringRes
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.remoto.dto.EstacionEnVivoDto
import com.tecsup.grifo.movil.datos.remoto.dto.ResumenEjecutivoDto
import com.tecsup.grifo.movil.datos.remoto.dto.VolumenDto
import java.math.BigDecimal

data class SedeOpcion(val id: Int, val codigo: String)

data class FilaDePrecio(val producto: String, val precio: BigDecimal)

/** Las cifras de hoy de la sede elegida (o de todas). Todo viene de la API; la app no suma montos. */
data class IndicadoresDeHoy(
    val total: BigDecimal,
    /** Contra ayer a la misma hora; null si ayer no hubo ventas a esa hora. */
    val variacion: BigDecimal?,
    val volumenes: List<VolumenDto>?,
    val galones: BigDecimal,
    val comprobantes: Long,
    val comprobantesEnCola: Long,
    val comprobantesRechazados: Long,
    val cajasAbiertas: Int,
    /** (código de sede, cajas abiertas), solo cuando se miran todas las sedes. */
    val cajasPorSede: List<Pair<String, Int>>,
)

/** Algo real que atender. Bloqueo lleva a Emergencia; Alertas, al monitor de la estación (o a la lista). */
sealed interface AvisoDeInicio {
    data class Bloqueo(val codigo: String, val motivo: String?) : AvisoDeInicio
    data class Alertas(val cantidad: Long, val estacionId: Int?) : AvisoDeInicio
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
) {
    val sedes: List<SedeOpcion> get() = resumen?.detalle.orEmpty().map { SedeOpcion(it.estacionId, it.codigo) }

    /** Las estaciones a las que se refieren las cifras: la elegida, o todas si no hay una elegida válida. */
    val estaciones: List<EstacionEnVivoDto>
        get() {
            val todas = resumen?.detalle.orEmpty()
            return todas.filter { it.estacionId == sedeId }.ifEmpty { todas }
        }

    private val todasLasSedes: Boolean get() = resumen?.detalle.orEmpty().none { it.estacionId == sedeId }

    val indicadores: IndicadoresDeHoy?
        get() {
            val r = resumen ?: return null
            val ambito = estaciones
            val sede = ambito.singleOrNull()?.takeIf { !todasLasSedes }
            return IndicadoresDeHoy(
                total = sede?.hoy?.total ?: r.total,
                variacion = if (sede != null) sede.hoy.variacion else r.variacion,
                volumenes = sede?.hoy?.volumenes ?: r.volumenes,
                galones = sede?.hoy?.galones ?: r.galones,
                comprobantes = sede?.hoy?.ventas ?: r.ventas,
                comprobantesEnCola = ambito.sumOf { it.comprobantes.enCola },
                comprobantesRechazados = ambito.sumOf { it.comprobantes.rechazadosHoy },
                cajasAbiertas = ambito.sumOf { it.cajasAbiertas.size },
                cajasPorSede = if (sede == null) ambito.map { it.codigo to it.cajasAbiertas.size } else emptyList(),
            )
        }

    val alertas: Long get() = resumen?.alertas ?: 0

    val avisos: List<AvisoDeInicio>
        get() {
            val r = resumen ?: return emptyList()
            val bloqueos = r.detalle.filter { it.bloqueada }.map { AvisoDeInicio.Bloqueo(it.codigo, it.bloqueoMotivo) }
            val conAlertas = r.detalle.filter { it.alertas.isNotEmpty() }
            val alertasAviso = if (r.alertas > 0) listOf(AvisoDeInicio.Alertas(r.alertas, conAlertas.singleOrNull()?.estacionId)) else emptyList()
            return bloqueos + alertasAviso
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

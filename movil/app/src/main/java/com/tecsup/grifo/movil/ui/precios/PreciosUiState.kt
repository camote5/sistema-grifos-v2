package com.tecsup.grifo.movil.ui.precios

import androidx.annotation.StringRes
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.remoto.dto.PrecioHistorialDto
import com.tecsup.grifo.movil.datos.remoto.dto.PrecioPorEstacionDto
import com.tecsup.grifo.movil.datos.remoto.dto.ProductoDto
import com.tecsup.grifo.movil.ui.componentes.SedeOpcion
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.OffsetDateTime

/** El precio que cobra una sede por un combustible. origen: ESTACION (propio, de ms-precios) o EMPRESA. */
data class PrecioVigente(val productoId: Int, val producto: String, val precio: BigDecimal, val vigenteDesde: String?, val origen: String)

/** Un cambio de precio: de anterior a nuevo en ese instante. Las diferencias salen de dos precios consecutivos de la API. */
data class CambioDePrecio(val instante: OffsetDateTime, val anterior: BigDecimal, val nuevo: BigDecimal) {
    val diferencia: BigDecimal get() = nuevo.subtract(anterior)
    val sube: Boolean get() = diferencia.signum() > 0
    val porcentaje: BigDecimal get() = if (anterior.signum() == 0) BigDecimal.ZERO else diferencia.multiply(CIEN).divide(anterior, 1, RoundingMode.HALF_UP)
}

/** Lo que pasó con el precio de un combustible en una sede durante la ventana de días. cambios va del más antiguo al más reciente. */
data class MovimientosDePrecio(
    val desde: OffsetDateTime,
    val hasta: OffsetDateTime,
    val precioInicial: BigDecimal?,
    val precioActual: BigDecimal?,
    val instanteInicial: OffsetDateTime?,
    val cambios: List<CambioDePrecio>,
    val minimo: BigDecimal?,
    val maximo: BigDecimal?,
) {
    val sinCambios: Boolean get() = cambios.isEmpty()
    val subidas: Int get() = cambios.count { it.sube }
    val bajadas: Int get() = cambios.count { !it.sube }
    val variacion: BigDecimal? get() = if (precioInicial != null && precioActual != null) precioActual.subtract(precioInicial) else null
    val variacionPorcentaje: BigDecimal?
        get() = variacion?.takeIf { precioInicial != null && precioInicial.signum() != 0 }
            ?.multiply(CIEN)?.divide(precioInicial, 1, RoundingMode.HALF_UP)
}

private val CIEN = BigDecimal(100)

/**
 * Los movimientos de la ventana (por defecto 30 días) a partir del historial de la API, que llega del más reciente al
 * más antiguo. Un precio anterior a la ventana es el precio con que empieza; no cuenta como cambio.
 */
fun movimientosDe(historial: List<PrecioHistorialDto>, ahora: Instant, dias: Long = 30): MovimientosDePrecio {
    val hasta = ahora.atZone(LIMA).toOffsetDateTime()
    val desde = hasta.minusDays(dias)
    val ordenados = historial.map { OffsetDateTime.parse(it.vigenteDesde) to it.precio }.sortedBy { it.first }
    val previo = ordenados.lastOrNull { !it.first.isAfter(desde) }
    val enVentana = ordenados.filter { it.first.isAfter(desde) }
    val inicial = previo ?: enVentana.firstOrNull()
    val posteriores = if (previo != null) enVentana else enVentana.drop(1)
    val cambios = mutableListOf<CambioDePrecio>()
    var anterior = inicial?.second
    posteriores.forEach { (instante, precio) ->
        if (anterior != null && precio.compareTo(anterior) != 0) cambios += CambioDePrecio(instante, anterior!!, precio)
        anterior = precio
    }
    val aplicados = listOfNotNull(inicial?.second) + posteriores.map { it.second }
    return MovimientosDePrecio(
        desde = desde, hasta = hasta, precioInicial = inicial?.second, precioActual = anterior,
        instanteInicial = inicial?.first?.let { if (it.isBefore(desde)) desde else it },
        cambios = cambios, minimo = aplicados.minOrNull(), maximo = aplicados.maxOrNull(),
    )
}

/** Huso horario de la API: las fechas del historial llegan en hora de Lima. */
internal val LIMA: java.time.ZoneId = java.time.ZoneId.of("America/Lima")

/** El diálogo de cambiar precio de un combustible. error es un texto de la app; mensajeApi, el de la API tal cual. */
/** En qué va el cambio: escribir precio y motivo, confirmar el salto que avisó ms-precios, o escribir el precio otra vez. */
enum class PasoDePrecio { DATOS, CONFIRMAR, REPETIR }

data class DialogoDePrecio(
    val productoId: Int,
    val producto: String,
    val precioActual: BigDecimal?,
    @StringRes val error: Int? = null,
    val mensajeApi: String? = null,
    val enviando: Boolean = false,
    val paso: PasoDePrecio = PasoDePrecio.DATOS,
    /** La sede en la que rige el cambio (su código). */
    val sede: String = "",
)

data class PreciosUiState(
    val cargando: Boolean = true,
    val error: ErrorCarga? = null,
    val productos: List<ProductoDto> = emptyList(),
    /** El precio de cada sede por combustible (clave: id del combustible). */
    val porEstacion: Map<Int, List<PrecioPorEstacionDto>> = emptyMap(),
    val sedeId: Int? = null,
    val productoGraficoId: Int? = null,
    val historialCargando: Boolean = false,
    val historialError: ErrorCarga? = null,
    val historial: List<PrecioHistorialDto> = emptyList(),
    val movimientos: MovimientosDePrecio? = null,
    val dialogo: DialogoDePrecio? = null,
    /** La API dijo que los precios los publica ms-precios: no se vuelve a ofrecer cambiarlos a mano. */
    val cambioBloqueado: Boolean = false,
    @StringRes val mensaje: Int? = null,
    val actualizando: Boolean = false,
    /** Cuándo se cargaron los precios que se ven; null si aún no hay. */
    val actualizadoEn: Instant? = null,
    /** La última recarga falló: los precios que se ven son los anteriores y la pantalla lo dice. */
    val errorDeActualizacion: ErrorCarga? = null,
    /** El historial es el de la empresa, porque la sede elegida cobra el precio de la empresa. */
    val historialDeEmpresa: Boolean = false,
    /** dd/mm desde cuando la sede cobra su propio precio, si la API no da el precio anterior para mostrar el cambio. */
    val precioPropioDesde: String? = null,
) {
    val sedes: List<SedeOpcion>
        get() = porEstacion.values.flatten().distinctBy { it.estacionId }.map { SedeOpcion(it.estacionId, it.estacionCodigo) }

    /** La sede elegida; si no hay una válida, la primera. */
    val sedeActiva: Int? get() = sedes.firstOrNull { it.id == sedeId }?.id ?: sedes.firstOrNull()?.id

    val vigentes: List<PrecioVigente>
        get() = productos.mapNotNull { p ->
            porEstacion[p.id]?.firstOrNull { it.estacionId == sedeActiva }
                ?.let { PrecioVigente(p.id, p.nombre, it.precio, it.vigenteDesde, it.origen) }
        }

    val productoDelGrafico: ProductoDto? get() = productos.firstOrNull { it.id == productoGraficoId } ?: productos.firstOrNull()
}

/**
 * El historial propio de una sede más, si la API lo da, el precio de la empresa que regía justo antes de que la sede
 * tuviera precio propio: así el primer precio propio se ve como un cambio y no como «sin cambios». No inventa datos:
 * si la empresa no tenía precio anterior, devuelve el historial propio tal cual.
 */
fun conPrecioAnterior(propio: List<PrecioHistorialDto>, empresa: List<PrecioHistorialDto>): List<PrecioHistorialDto> {
    val primero = propio.minByOrNull { OffsetDateTime.parse(it.vigenteDesde) } ?: return propio
    val inicio = OffsetDateTime.parse(primero.vigenteDesde)
    val anterior = empresa.filter { OffsetDateTime.parse(it.vigenteDesde).isBefore(inicio) }
        .maxByOrNull { OffsetDateTime.parse(it.vigenteDesde) } ?: return propio
    return propio + PrecioHistorialDto(anterior.precio, anterior.vigenteDesde, primero.vigenteDesde, false, null)
}

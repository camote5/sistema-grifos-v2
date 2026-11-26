package com.tecsup.grifo.movil.datos.remoto.dto

import java.math.BigDecimal

/**
 * Lo que la app lee de un reporte (docs/v2/backend.md 4.7): ventas, comparación con el período anterior y
 * combustible. Los montos llegan como BigDecimal y se muestran tal cual; la app no los calcula.
 */
data class ReporteDto(
    val periodo: PeriodoInfoDto,
    val ventas: VentasDelReporteDto,
    val comparacion: ComparacionDto,
    val combustible: CombustibleDelReporteDto,
)

data class PeriodoInfoDto(
    val tipo: String,
    val clave: String,
    val desde: String,
    val hasta: String,
    val estacionId: Int?,
    val estacionCodigo: String?,
)

/** ticketPromedio es null si no hubo ventas. */
data class VentasDelReporteDto(
    val cantidad: Long,
    val anuladas: Long,
    val total: BigDecimal,
    val porMedioDePago: Map<String, BigDecimal>,
    val porComprobante: Map<String, BigDecimal>,
    val ticketPromedio: BigDecimal?,
)

/** Las variaciones son null si el período anterior no tuvo ventas. variacionGalones suma todas las unidades. */
data class ComparacionDto(
    val periodoAnterior: String,
    val ventasAnterior: Long,
    val totalAnterior: BigDecimal,
    val galonesAnterior: BigDecimal,
    val variacionTotal: BigDecimal?,
    val variacionGalones: BigDecimal?,
    /** El volumen del período anterior por unidad (como combustible.volumenes). Null si la API es anterior a este campo. */
    val volumenesAnterior: List<VolumenDto>? = null,
    /** Cambio porcentual por unidad, solo de las unidades que también vendió el período anterior. */
    val variacionPorUnidad: List<VariacionDeVolumenDto>? = null,
)

data class VariacionDeVolumenDto(val unidad: String, val variacion: BigDecimal)

data class CombustibleDelReporteDto(
    val galones: BigDecimal,
    val porProducto: List<ProductoDelReporteDto>,
    val volumenes: List<VolumenDto>,
)

/** galones es la cantidad vendida, en la unidad del producto (GAL, L o M3). */
data class ProductoDelReporteDto(
    val codigo: String,
    val nombre: String,
    val galones: BigDecimal,
    val importe: BigDecimal,
    val unidad: String,
)

/** Lo vendido un día entre todas las estaciones elegidas (solo días con ventas): el total lo calcula la API. */
data class TotalDeDiaDto(val fecha: String, val ventas: Long, val total: BigDecimal, val volumenes: List<VolumenDto>)

/** Una fila de la serie: lo vendido un día en una estación (solo días con ventas). fecha es AAAA-MM-DD. */
data class PuntoDeSerieDto(
    val fecha: String,
    val estacionId: Int,
    val estacionCodigo: String,
    val ventas: Long,
    val total: BigDecimal,
    val volumenes: List<VolumenDto>,
)

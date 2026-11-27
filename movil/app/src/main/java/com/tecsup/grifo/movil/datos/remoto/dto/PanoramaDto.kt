package com.tecsup.grifo.movil.datos.remoto.dto

import java.math.BigDecimal

/**
 * El panorama de precios tal como lo da la API. Todo lo calcula el servidor: la app muestra montos y porcentajes
 * (BigDecimal) sin operarlos. Los campos desconocidos se ignoran. Gson deja en null lo que falta aunque el tipo no lo
 * permita: PanoramaRepository normaliza las listas antes de entregar el panorama.
 */
data class PanoramaDto(
    val disponible: Boolean = false,
    val consultadoEn: String? = null,
    val desactualizado: Boolean = false,
    /** Cuándo calculó ms-precios este panorama; es «la hora del dato» cuando está desactualizado. */
    val generadoEn: String? = null,
    val senales: List<SenalDto> = emptyList(),
    val pronostico: PronosticoDto? = null,
    val alertas: List<AlertaDto> = emptyList(),
)

/** Una señal del mercado (BRENT, WTI, TC_VENTA) con su variación; variacionPct es null si no hubo dato en la ventana. */
data class SenalDto(
    val tipo: String? = null,
    val valor: BigDecimal? = null,
    val unidad: String? = null,
    val fechaDato: String? = null,
    val variacionPct: BigDecimal? = null,
    val dias: Int? = null,
    val vigente: Boolean? = null,
)

/**
 * resultado: SUBIDA_PROBABLE, SUBIDA_POSIBLE, BAJADA_PROBABLE, BAJADA_POSIBLE, SIN_CAMBIO o NO_ESTIMABLE.
 * aciertoPct solo llega con historial suficiente; rangoMin y rangoMax, con al menos 3 casos.
 */
data class PronosticoDto(
    val resultado: String? = null,
    val titulo: String? = null,
    val condiciones: List<CondicionDto> = emptyList(),
    val aciertos: Int? = null,
    val repasadas: Int? = null,
    val aciertoPct: BigDecimal? = null,
    val rangoMin: BigDecimal? = null,
    val rangoMax: BigDecimal? = null,
    val productoDelRango: String? = null,
)

/** cumple es null cuando no hay dato para evaluar la condición. */
data class CondicionDto(
    val texto: String? = null,
    val valorHoy: String? = null,
    val cumple: Boolean? = null,
)

/** gravedad: ALTA, MEDIA o BAJA. producto es la clave del catálogo; productoDelRango, su nombre para mostrar. */
data class AlertaDto(
    val tipo: String? = null,
    val gravedad: String? = null,
    val titulo: String? = null,
    val detalle: String? = null,
    val sede: String? = null,
    val producto: String? = null,
    val productoDelRango: String? = null,
    val desde: String? = null,
)

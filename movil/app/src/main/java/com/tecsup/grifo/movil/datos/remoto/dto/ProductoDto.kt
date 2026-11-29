package com.tecsup.grifo.movil.datos.remoto.dto

import java.math.BigDecimal

data class ProductoDto(val id: Int, val codigo: String, val nombre: String, val precioVigente: BigDecimal?,
    val unidad: String? = null,
    /** La clave del catálogo de combustibles (GASOHOL_REGULAR…): con ella ms-precios sabe de qué combustible se habla. */
    val clave: String? = null)

/**
 * El precio que fija el dueño a mano en una sede (ms-precios, «emergencia»). confirmado: ya vio el salto respecto del
 * precio actual; precioRepetido: lo escribió por segunda vez (cambios de 25 % o más).
 */
data class PrecioDeEmergenciaRequest(val sede: String, val producto: String, val precio: BigDecimal, val motivo: String,
    val confirmado: Boolean? = null, val precioRepetido: BigDecimal? = null)

data class PrecioDeEmergenciaDto(val precio: BigDecimal?, val precioAnterior: BigDecimal? = null, val advertencia: String? = null)

/**
 * El precio que cobra una estación. origen: ESTACION si tiene precio propio (el que publica ms-precios)
 * o EMPRESA si cobra el de toda la empresa. vigenteDesde llega en hora de Lima.
 */
data class PrecioPorEstacionDto(
    val estacionId: Int,
    val estacionCodigo: String,
    val estacionNombre: String,
    val precio: BigDecimal,
    val vigenteDesde: String?,
    val origen: String,
)

/** Un precio del historial, del más reciente al más antiguo. vigenteHasta es null en el vigente. */
data class PrecioHistorialDto(
    val precio: BigDecimal,
    val vigenteDesde: String,
    val vigenteHasta: String?,
    val vigente: Boolean,
    val registradoPor: Int?,
)

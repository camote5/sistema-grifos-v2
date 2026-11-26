package com.tecsup.grifo.movil.datos.remoto.dto

import java.math.BigDecimal

data class ProductoDto(val id: Int, val codigo: String, val nombre: String, val precioVigente: BigDecimal?,
    val unidad: String? = null)

data class PrecioRequest(val precio: BigDecimal)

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

package com.tecsup.grifo.movil.datos.remoto.dto

import java.math.BigDecimal

/**
 * Un cálculo de ms-precios (`GET /precios/api/v1/calculos`): el precio que propone para un combustible (producto es la
 * clave del catálogo, como ProductoDto.clave) en una sede, a partir del costo de planta de una lista de Petroperú.
 * resultado: PENDIENTE, PUBLICADO, RETENIDO o FORZADO; motivo explica una retención o un forzado. costo, precio, lista y
 * motivo pueden venir nulos (un cálculo sin costo en la lista). Las fechas llegan en hora de Lima.
 */
data class CalculoDto(
    val id: Long? = null,
    val sede: String? = null,
    val producto: String? = null,
    val lista: String? = null,
    val costo: BigDecimal? = null,
    val precio: BigDecimal? = null,
    val resultado: String? = null,
    val motivo: String? = null,
    val vigenteDesde: String? = null,
    val creadoEn: String? = null,
)

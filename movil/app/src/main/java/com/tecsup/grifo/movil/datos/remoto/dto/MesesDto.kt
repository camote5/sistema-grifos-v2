package com.tecsup.grifo.movil.datos.remoto.dto

import java.math.BigDecimal

/**
 * Las ventas por mes y sede del centro (`GET /api/v1/reportes/meses?desde=AAAA-MM&hasta=AAAA-MM[&sede=CODIGO]`, hasta 24
 * meses). meses trae una fila por mes × sede (ceros si no hubo ventas) y totalesPorSede el total del rango de cada sede:
 * todo lo suma la API; la app no suma dinero. Gson deja en null las listas que faltan: ReportesRepository las normaliza.
 */
data class MesesDto(
    val desde: String? = null,
    val hasta: String? = null,
    val sedes: List<SedeDeMesesDto> = emptyList(),
    val meses: List<MesDeSedeDto> = emptyList(),
    val totalesPorSede: List<TotalDeSedeDto> = emptyList(),
)

data class SedeDeMesesDto(val id: Int, val codigo: String, val nombre: String? = null)

/** Lo vendido en un mes (AAAA-MM) en una sede. ticketPromedio es null o cero si no hubo ventas. */
data class MesDeSedeDto(
    val mes: String,
    val sedeId: Int,
    val sedeCodigo: String? = null,
    val ventas: Long = 0,
    val total: BigDecimal = BigDecimal.ZERO,
    val ticketPromedio: BigDecimal? = null,
    val volumenes: List<VolumenDto>? = null,
)

/** El total del rango pedido en una sede, calculado por la API. */
data class TotalDeSedeDto(
    val sedeId: Int,
    val sedeCodigo: String? = null,
    val ventas: Long = 0,
    val total: BigDecimal = BigDecimal.ZERO,
    val ticketPromedio: BigDecimal? = null,
)

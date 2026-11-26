package com.tecsup.grifo.movil.ui.componentes

import com.tecsup.grifo.movil.datos.remoto.dto.ResumenEjecutivoDto
import com.tecsup.grifo.movil.datos.remoto.dto.VolumenDto
import java.math.BigDecimal

data class SedeOpcion(val id: Int, val codigo: String)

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

/**
 * Las cifras de hoy de la sede elegida, o de toda la empresa si sedeId es null o no es de ninguna sede. Los montos
 * son los que entrega la API: la app no los suma.
 */
fun indicadoresDe(resumen: ResumenEjecutivoDto?, sedeId: Int?): IndicadoresDeHoy? {
    val r = resumen ?: return null
    val todas = r.detalle
    val sede = todas.firstOrNull { it.estacionId == sedeId }
    val ambito = if (sede != null) listOf(sede) else todas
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

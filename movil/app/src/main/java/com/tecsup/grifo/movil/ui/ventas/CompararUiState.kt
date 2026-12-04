package com.tecsup.grifo.movil.ui.ventas

import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.remoto.dto.MesesDto
import com.tecsup.grifo.movil.datos.remoto.dto.TotalDeSedeDto
import com.tecsup.grifo.movil.ui.componentes.SedeOpcion
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.YearMonth

/** Qué se compara: dos meses, dos años o las sedes en un rango de meses. */
enum class TipoDeComparacion { MESES, ANIOS, SEDES }

/** Lo que llegó para dos meses: cada mes con su propia llamada (desde = hasta = el mes). */
data class DatosDeMeses(val mesA: YearMonth, val mesB: YearMonth, val a: MesesDto, val b: MesesDto)

/** Lo que llegó para dos años: una llamada por año (de enero a diciembre). */
data class DatosDeAnios(val anioA: Int, val anioB: Int, val a: MesesDto, val b: MesesDto)

/** Lo que llegó para los últimos [meses] meses (de desde a hasta, el mes en curso incluido). */
data class DatosDeSedes(val meses: Int, val desde: YearMonth, val hasta: YearMonth, val datos: MesesDto)

/**
 * Una sede en la comparación de dos meses. Las cifras son de la API; las variaciones, el cambio porcentual del primer
 * mes al segundo (null si el primero no tuvo ventas: no hay base).
 */
data class FilaDeMeses(
    val sedeId: Int,
    val codigo: String,
    val nombre: String,
    val a: TotalDeSedeDto?,
    val b: TotalDeSedeDto?,
) {
    val variacionTotal: BigDecimal? get() = variacionPorcentual(a?.total, b?.total)
    val variacionVentas: BigDecimal? get() = variacionPorcentual(a?.ventas?.toBigDecimal(), b?.ventas?.toBigDecimal())
    val variacionTicket: BigDecimal? get() = variacionPorcentual(a?.ticketPromedio, b?.ticketPromedio)
}

/** Los 12 meses de un año en una sede: el total de cada mes (de la API; cero si no vendió) y la proporción para la barra. */
data class BarrasDeAnio(val anio: Int, val totales: List<BigDecimal>, val proporciones: List<Float>) {
    /** El mes (0..11) con más ventas; null si no vendió nada. */
    val mejorMes: Int? get() = totales.withIndex().maxByOrNull { it.value }?.takeIf { it.value.signum() > 0 }?.index
}

/** El total de un año de una sede (totalesPorSede de la API) en los dos años, con su variación. */
data class TotalDeAnio(val sedeId: Int, val codigo: String, val nombre: String, val a: BigDecimal?, val b: BigDecimal?) {
    val variacion: BigDecimal? get() = variacionPorcentual(a, b)
}

/** Una sede en el ranking: su total del rango (de la API) y el ancho de su barra respecto a la primera. */
data class PuestoDeSede(val sedeId: Int, val codigo: String, val nombre: String, val total: BigDecimal, val ventas: Long,
    val ticketPromedio: BigDecimal?, val proporcion: Float)

data class CompararUiState(
    val tipo: TipoDeComparacion = TipoDeComparacion.MESES,
    /** El mes en curso: ningún selector pasa de él. */
    val mesActual: YearMonth,
    val mesA: YearMonth = mesActual.minusMonths(2),
    val mesB: YearMonth = mesActual.minusMonths(1),
    val anioA: Int = mesActual.year - 1,
    val anioB: Int = mesActual.year,
    /** 3, 6 o 12 meses. */
    val rango: Int = 6,
    /** La sede de las barras por mes en Años; null es la primera. */
    val sedeDeAnios: Int? = null,
    val cargando: Boolean = false,
    val error: ErrorCarga? = null,
    /** El centro aún no tiene la ruta (404, o 403 por su regla «todo lo demás se niega»). */
    val noDisponible: Boolean = false,
    val meses: DatosDeMeses? = null,
    val anios: DatosDeAnios? = null,
    val sedes: DatosDeSedes? = null,
) {
    val puedeAvanzarMesA: Boolean get() = mesA < mesActual
    val puedeAvanzarMesB: Boolean get() = mesB < mesActual
    val puedeAvanzarAnioA: Boolean get() = anioA < mesActual.year
    val puedeAvanzarAnioB: Boolean get() = anioB < mesActual.year

    /** Los datos de los dos meses elegidos; null mientras llegan los de otra elección. */
    val datosDeMeses: DatosDeMeses? get() = meses?.takeIf { it.mesA == mesA && it.mesB == mesB }
    val datosDeAnios: DatosDeAnios? get() = anios?.takeIf { it.anioA == anioA && it.anioB == anioB }
    val datosDeSedes: DatosDeSedes? get() = sedes?.takeIf { it.meses == rango }

    /** Lo que corresponde a la opción elegida ya llegó. */
    val hayDatos: Boolean
        get() = when (tipo) {
            TipoDeComparacion.MESES -> datosDeMeses != null
            TipoDeComparacion.ANIOS -> datosDeAnios != null
            TipoDeComparacion.SEDES -> datosDeSedes != null
        }

    /** Por sede, cada mes con lo suyo (totalesPorSede de la llamada de ese mes). */
    val filasDeMeses: List<FilaDeMeses>
        get() {
            val d = datosDeMeses ?: return emptyList()
            val nombres = nombresDeSedes(d.a, d.b)
            val ids = (d.a.totalesPorSede.map { it.sedeId } + d.b.totalesPorSede.map { it.sedeId } + nombres.keys).distinct().sorted()
            return ids.map { id ->
                val a = d.a.totalesPorSede.firstOrNull { it.sedeId == id }
                val b = d.b.totalesPorSede.firstOrNull { it.sedeId == id }
                val (codigo, nombre) = nombres[id] ?: ((a?.sedeCodigo ?: b?.sedeCodigo ?: "#$id") to (a?.sedeCodigo ?: b?.sedeCodigo ?: "#$id"))
                FilaDeMeses(id, codigo, nombre, a, b)
            }
        }

    /** Las sedes que trae la comparación de años, para elegir la de las barras por mes. */
    val sedesDeAnios: List<SedeOpcion>
        get() {
            val d = datosDeAnios ?: return emptyList()
            return nombresDeSedes(d.a, d.b).map { (id, n) -> SedeOpcion(id, n.first) }.sortedBy { it.id }
        }

    val sedeDeAniosActiva: Int? get() = sedesDeAnios.firstOrNull { it.id == sedeDeAnios }?.id ?: sedesDeAnios.firstOrNull()?.id

    /** Las barras de los 12 meses de cada año de la sede elegida, con una sola escala para los dos años. */
    val barrasDeAnios: Pair<BarrasDeAnio, BarrasDeAnio>?
        get() {
            val d = datosDeAnios ?: return null
            val sede = sedeDeAniosActiva ?: return null
            fun totales(dto: MesesDto, anio: Int) = (1..12).map { m ->
                val clave = YearMonth.of(anio, m).toString()
                dto.meses.firstOrNull { it.sedeId == sede && it.mes == clave }?.total ?: BigDecimal.ZERO
            }
            val a = totales(d.a, d.anioA)
            val b = totales(d.b, d.anioB)
            val mayor = (a + b).maxOrNull() ?: BigDecimal.ZERO
            return BarrasDeAnio(d.anioA, a, a.map { proporcionDe(it, mayor) }) to BarrasDeAnio(d.anioB, b, b.map { proporcionDe(it, mayor) })
        }

    /** El total de cada año por sede: lo da la API (totalesPorSede de cada llamada); la app no suma los meses. */
    val totalesDeAnios: List<TotalDeAnio>
        get() {
            val d = datosDeAnios ?: return emptyList()
            return nombresDeSedes(d.a, d.b).toSortedMap().map { (id, n) ->
                TotalDeAnio(id, n.first, n.second, d.a.totalesPorSede.firstOrNull { it.sedeId == id }?.total,
                    d.b.totalesPorSede.firstOrNull { it.sedeId == id }?.total)
            }
        }

    /** Las sedes de mayor a menor total en el rango; la barra de cada una es relativa a la primera. */
    val ranking: List<PuestoDeSede>
        get() {
            val d = datosDeSedes ?: return emptyList()
            val nombres = nombresDeSedes(d.datos)
            val orden = d.datos.totalesPorSede.sortedWith(compareByDescending<TotalDeSedeDto> { it.total }.thenBy { it.sedeId })
            val mayor = orden.firstOrNull()?.total ?: return emptyList()
            return orden.map { t ->
                val (codigo, nombre) = nombres[t.sedeId] ?: ((t.sedeCodigo ?: "#${t.sedeId}") to (t.sedeCodigo ?: "#${t.sedeId}"))
                PuestoDeSede(t.sedeId, codigo, nombre, t.total, t.ventas, t.ticketPromedio, proporcionDe(t.total, mayor))
            }
        }

    /** La sede que más vendió y la que menos (solo con dos o más sedes y alguna venta). */
    val masYMenos: Pair<PuestoDeSede, PuestoDeSede>?
        get() = ranking.takeIf { it.size >= 2 && it.first().total.signum() > 0 }?.let { it.first() to it.last() }
}

/** Código y nombre de cada sede (por id) según las respuestas; si falta el nombre, el código. */
private fun nombresDeSedes(vararg datos: MesesDto): Map<Int, Pair<String, String>> {
    val nombres = linkedMapOf<Int, Pair<String, String>>()
    datos.forEach { d -> d.sedes.forEach { s -> nombres.putIfAbsent(s.id, s.codigo to (s.nombre?.takeIf { it.isNotBlank() } ?: s.codigo)) } }
    return nombres
}

/**
 * El cambio porcentual de a a b con un decimal: (b − a) × 100 / a. Solo resta y divide dos cifras del servidor; null si
 * falta alguna o si a es cero (no hay base para comparar).
 */
fun variacionPorcentual(a: BigDecimal?, b: BigDecimal?): BigDecimal? {
    if (a == null || b == null || a.signum() == 0) return null
    return b.subtract(a).multiply(BigDecimal(100)).divide(a.abs(), 1, RoundingMode.HALF_UP)
}

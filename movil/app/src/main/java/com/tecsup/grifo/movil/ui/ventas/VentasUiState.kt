package com.tecsup.grifo.movil.ui.ventas

import androidx.compose.ui.graphics.Color
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.PeriodoDeVentas
import com.tecsup.grifo.movil.datos.RotuloDePeriodo
import com.tecsup.grifo.movil.datos.remoto.dto.PuntoDeSerieDto
import com.tecsup.grifo.movil.datos.remoto.dto.ReporteDto
import com.tecsup.grifo.movil.datos.remoto.dto.VolumenDto
import java.time.Instant
import java.time.LocalDate
import com.tecsup.grifo.movil.datos.remoto.dto.ResumenEjecutivoDto
import com.tecsup.grifo.movil.datos.remoto.dto.VentaRecienteDto
import com.tecsup.grifo.movil.ui.componentes.IndicadoresDeHoy
import com.tecsup.grifo.movil.ui.componentes.SedeOpcion
import com.tecsup.grifo.movil.ui.componentes.indicadoresDe
import com.tecsup.grifo.movil.ui.theme.Accion
import java.math.BigDecimal
import java.math.RoundingMode

/** Una sede en el gráfico: su venta de hoy (monto de la API) y el ancho de su barra respecto a la mayor. */
data class BarraDeSede(val codigo: String, val nombre: String, val total: BigDecimal, val proporcion: Float)

/**
 * Un medio de pago: su monto (de la API), su porcentaje del total pagado y la proporción de su tramo. El porcentaje
 * y la proporción son solo de dibujo y lectura: no son montos.
 */
data class MedioDePagoVista(val medio: String, val monto: BigDecimal, val porcentaje: Int, val proporcion: Float)

/** Lo que se pidió para un período y una sede, con su serie por día. Lleva su propio período: se rotula con él. */
data class DatosDePeriodo(
    val periodo: PeriodoDeVentas,
    val sedeId: Int?,
    val reporte: ReporteDto,
    val serie: List<PuntoDeSerieDto>,
    val cargadoEn: Instant,
)

enum class TipoDePeriodo { HOY, SEMANA, MES }

/** Las cifras del período que se muestran arriba: todas de la API. */
data class TotalesVista(
    val periodo: PeriodoDeVentas,
    val total: BigDecimal,
    /** Contra el período anterior ya terminado; null si no tuvo ventas o si el período sigue en curso (no se dibuja flecha). */
    val variacion: BigDecimal?,
    val volumenes: List<VolumenDto>,
    val galones: BigDecimal,
    /** Solo con una unidad y con el período terminado: galones y m³ no se suman, así que con varias no hay una variación honesta. */
    val variacionVolumen: BigDecimal?,
    /** En un período en curso: lo vendido en el anterior completo (cifra de la API) en lugar de una flecha engañosa. */
    val anteriorCompleto: BigDecimal?,
    /** Igual para el volumen, solo con una unidad. */
    val volumenAnteriorCompleto: VolumenDto?,
    val comprobantes: Long,
    val anuladas: Long,
    val ticketPromedio: BigDecimal?,
    /** El período aún no termina: la API lo compara con el anterior completo, así que no se muestra variación. */
    val enCurso: Boolean,
)

/** Una línea del gráfico por día: una por sede. montos y proporciones tienen un valor por día de [LineasVista.dias]. */
data class SerieVista(
    val sedeId: Int,
    val nombre: String,
    val montos: List<BigDecimal>,
    val proporciones: List<Float>,
    val color: Color,
    val punteado: Int,
)

/** ultimoEnCurso: el último día dibujado es hoy y aún no termina (el último punto se dibuja hueco). */
data class LineasVista(val dias: List<LocalDate>, val series: List<SerieVista>, val maximo: BigDecimal, val ultimoEnCurso: Boolean)

data class MejorDia(val fecha: LocalDate, val total: BigDecimal)

data class FilaDeCombustible(
    val nombre: String, val importe: BigDecimal, val cantidad: BigDecimal, val unidad: String, val proporcion: Float,
)

data class VentasUiState(
    val cargando: Boolean = true,
    val actualizando: Boolean = false,
    val resumen: ResumenEjecutivoDto? = null,
    val error: ErrorCarga? = null,
    /** La sede elegida; null es "Todas". */
    val sedeId: Int? = null,
    val hoy: LocalDate = PeriodoDeVentas.hoyEnLima(),
    val periodo: PeriodoDeVentas = PeriodoDeVentas.Dia(hoy),
    val datos: DatosDePeriodo? = null,
    val cargandoPeriodo: Boolean = false,
    val errorPeriodo: ErrorCarga? = null,
) {
    /** «Hoy»: las cifras salen del resumen en vivo; cualquier otro período sale de los reportes. */
    val enVivo: Boolean get() = periodo == PeriodoDeVentas.Dia(hoy)

    val tipo: TipoDePeriodo
        get() = when (periodo) {
            is PeriodoDeVentas.Dia -> TipoDePeriodo.HOY
            is PeriodoDeVentas.Semana -> TipoDePeriodo.SEMANA
            is PeriodoDeVentas.Mes -> TipoDePeriodo.MES
        }

    val puedeAvanzar: Boolean get() = periodo.puedeAvanzar(hoy)

    /** El período que se pidió (el del encabezado). */
    val rotulo: RotuloDePeriodo get() = periodo.rotulo(hoy)

    /** Los datos que corresponden justo al período y la sede elegidos; null mientras llegan o si falló. */
    val datosDelPeriodo: DatosDePeriodo? get() = datos?.takeIf { it.periodo == periodo && it.sedeId == sedeId }

    /**
     * De qué período son las cifras que se ven. Puede no ser el pedido: mientras llega la respuesta, o si falló, se
     * conservan las anteriores y se rotulan con su propio período, nunca con el pedido.
     */
    val rotuloDeDatos: RotuloDePeriodo get() = (datos?.periodo ?: periodo).rotulo(hoy)

    /** La sede de las cifras que se ven (siempre la elegida); null es «Todas las sedes». */
    val nombreDeSedeElegida: String?
        get() = sedeId?.let { id -> resumen?.detalle.orEmpty().firstOrNull { it.estacionId == id }?.let { it.nombre } }

    /**
     * Con «Hoy» solo valen los datos exactos del período (los extras del reporte). En los demás, al cambiar de período
     * se conservan los anteriores (con su rótulo), pero nunca los de otra sede: al cambiar de sede se ve cargando o el error.
     */
    private val fuente: DatosDePeriodo? get() = if (enVivo) datosDelPeriodo else datos?.takeIf { it.sedeId == sedeId }

    val totales: TotalesVista?
        get() {
            val d = fuente ?: return null
            val r = d.reporte
            val enCurso = !d.periodo.hasta().isBefore(hoy)
            return TotalesVista(
                periodo = d.periodo, total = r.ventas.total,
                volumenes = r.combustible.volumenes, galones = r.combustible.galones,
                variacion = if (enCurso) null else r.comparacion.variacionTotal,
                variacionVolumen = if (!enCurso && r.combustible.volumenes.size <= 1) r.comparacion.variacionGalones else null,
                anteriorCompleto = if (enCurso && r.comparacion.ventasAnterior > 0) r.comparacion.totalAnterior else null,
                volumenAnteriorCompleto = if (enCurso && r.comparacion.ventasAnterior > 0 && r.combustible.volumenes.size == 1)
                    VolumenDto(r.combustible.volumenes.single().unidad, r.comparacion.galonesAnterior) else null,
                comprobantes = r.ventas.cantidad, anuladas = r.ventas.anuladas, ticketPromedio = r.ventas.ticketPromedio,
                enCurso = enCurso,
            )
        }

    private fun nombreDeSede(id: Int, codigo: String): String = resumen?.detalle.orEmpty().firstOrNull { it.estacionId == id }?.nombre ?: codigo

    /** Una línea por sede con ventas en el período, un valor por día transcurrido (0 si ese día no vendió). */
    val lineas: LineasVista?
        get() {
            val d = fuente ?: return null
            if (d.periodo.desde() == d.periodo.hasta() || d.serie.isEmpty()) return null
            val ultimo = minOf(d.periodo.hasta(), hoy)
            val dias = generateSequence(d.periodo.desde()) { it.plusDays(1) }.takeWhile { !it.isAfter(ultimo) }.toList()
            if (dias.isEmpty()) return null
            val porSede = d.serie.groupBy { it.estacionId }.toSortedMap()
            val orden = (resumen?.detalle.orEmpty().map { it.estacionId } + porSede.keys).distinct().sorted()
            val montos = porSede.values.map { filas ->
                val porDia = filas.associate { LocalDate.parse(it.fecha) to it.total }
                dias.map { porDia[it] ?: BigDecimal.ZERO }
            }
            val maximo = montos.flatten().maxOrNull() ?: BigDecimal.ZERO
            val series = porSede.entries.mapIndexed { i, (id, filas) ->
                // Puesto estable por id de sede; color y trazo se combinan para no repetirse a la vez con más de 4 sedes.
                val puesto = orden.indexOf(id)
                SerieVista(id, nombreDeSede(id, filas.first().estacionCodigo), montos[i], montos[i].map { proporcionDe(it, maximo) },
                    COLORES_DE_SEDE[puesto % COLORES_DE_SEDE.size], (puesto + puesto / ESTILOS_DE_TRAZO) % ESTILOS_DE_TRAZO)
            }
            return LineasVista(dias, series, maximo, ultimoEnCurso = dias.last() == hoy)
        }

    /**
     * El día con más ventas de la serie. Suma, para cada día, las filas de sus sedes tal como las entrega la API: la
     * API no trae el total por día de todas las sedes juntas.
     */
    val mejorDia: MejorDia?
        get() {
            val d = fuente ?: return null
            if (d.periodo.desde() == d.periodo.hasta()) return null
            return totalesPorDia(d.serie).maxByOrNull { it.total }?.takeIf { it.total.signum() > 0 }
        }

    /** Un día suelto: sus barras por sede, con el monto de cada una tal como lo entrega la API. */
    val barrasDelDia: List<BarraDeSede>
        get() {
            val d = fuente ?: return emptyList()
            if (d.periodo.desde() != d.periodo.hasta()) return emptyList()
            val filas = d.serie.sortedBy { it.estacionId }
            val mayor = filas.maxOfOrNull { it.total } ?: return emptyList()
            return filas.map { BarraDeSede(it.estacionCodigo, nombreDeSede(it.estacionId, it.estacionCodigo), it.total, proporcionDe(it.total, mayor)) }
        }

    val combustible: List<FilaDeCombustible>
        get() {
            val productos = fuente?.reporte?.combustible?.porProducto.orEmpty()
            val mayor = productos.maxOfOrNull { it.importe } ?: return emptyList()
            return productos.map { FilaDeCombustible(it.nombre, it.importe, it.galones, it.unidad, proporcionDe(it.importe, mayor)) }
        }

    val comprobantes: List<MedioDePagoVista> get() = reparto(fuente?.reporte?.ventas?.porComprobante.orEmpty(), ORDEN_DE_COMPROBANTES)

    /** El ticket promedio de hoy, del reporte del día (el resumen en vivo no lo trae). */
    val ticketDeHoy: BigDecimal? get() = datosDelPeriodo?.reporte?.ventas?.ticketPromedio

    /** Cargando un período o una sede que aún no tiene ningún dato que mostrar. */
    val cargandoSinDatos: Boolean get() = !enVivo && fuente == null && cargandoPeriodo

    /** Falló y no hay nada que mostrar de lo elegido. */
    val errorSinDatos: ErrorCarga? get() = if (!enVivo && fuente == null) errorPeriodo else null

    /** Llega otro período: se ven las cifras anteriores con su rótulo y una barra de progreso. Un refresco en segundo plano no cuenta. */
    val cargandoOtroPeriodo: Boolean get() = cargandoPeriodo && fuente != null && datos?.periodo != periodo

    val sedes: List<SedeOpcion> get() = resumen?.detalle.orEmpty().map { SedeOpcion(it.estacionId, it.codigo) }

    private val sede get() = resumen?.detalle.orEmpty().firstOrNull { it.estacionId == sedeId }

    val indicadores: IndicadoresDeHoy? get() = indicadoresDe(resumen, sedeId)

    val barrasPorSede: List<BarraDeSede>
        get() {
            val detalle = resumen?.detalle.orEmpty()
            val mayor = detalle.maxOfOrNull { it.hoy.total } ?: return emptyList()
            return detalle.map { BarraDeSede(it.codigo, it.nombre, it.hoy.total, proporcionDe(it.hoy.total, mayor)) }
        }

    val mediosDePago: List<MedioDePagoVista>
        get() {
            if (!enVivo) return medios(fuente?.reporte?.ventas?.porMedioDePago.orEmpty())
            val montos = sede?.hoy?.porMedioDePago ?: resumen?.porMedioDePago ?: return emptyList()
            return medios(montos)
        }

    /** Las últimas ventas de la sede elegida, o de todas, la más reciente primero. */
    val ultimasVentas: List<Pair<String, VentaRecienteDto>>
        get() = resumen?.detalle.orEmpty().filter { sedeId == null || it.estacionId == sedeId || sede == null }
            .flatMap { e -> e.ultimasVentas.map { e.codigo to it } }
            .sortedByDescending { it.second.fechaHora }

    val sinVentas: Boolean
        get() = if (enVivo) (indicadores?.comprobantes ?: 0L) == 0L && resumen != null
        else fuente?.reporte?.ventas?.cantidad == 0L

    /** El vacío solo se muestra con datos al día: con la red caída se muestra el aviso de datos viejos. */
    val mostrarVacio: Boolean get() = sinVentas && !datosDesactualizados

    /** Hay datos, pero la última consulta falló: son cifras viejas y la pantalla lo dice. */
    val datosDesactualizados: Boolean
        get() = if (enVivo) resumen != null && error != null else fuente != null && errorPeriodo != null
}

/** El ancho de una barra respecto a la mayor, entre 0 y 1. */
fun proporcionDe(monto: BigDecimal, mayor: BigDecimal): Float =
    if (mayor.signum() <= 0) 0f else monto.divide(mayor, 4, RoundingMode.HALF_UP).toFloat().coerceIn(0f, 1f)

private val ORDEN_DE_MEDIOS = listOf("EFECTIVO", "TARJETA", "BILLETERA", "CREDITO", "MIXTO")
private val ORDEN_DE_COMPROBANTES = listOf("BOLETA", "FACTURA")

/** Colores de las líneas por sede; cada una además tiene su propio trazo (continuo, discontinuo…). */
private val COLORES_DE_SEDE = listOf(Accion, Color(0xFFC2410C), Color(0xFF334155), Color(0xFF0F766E))
private const val ESTILOS_DE_TRAZO = 4

/** Los medios con ventas, en un orden fijo; cada porcentaje y proporción es respecto a lo pagado entre todos ellos. */
fun medios(montos: Map<String, BigDecimal>): List<MedioDePagoVista> = reparto(montos, ORDEN_DE_MEDIOS)

/**
 * El reparto de un total entre sus partes (medios de pago, tipos de comprobante), en el orden dado, solo las que
 * tienen monto. Los porcentajes y proporciones son de lectura y dibujo: los montos son los de la API.
 */
fun reparto(montos: Map<String, BigDecimal>, orden: List<String>): List<MedioDePagoVista> {
    val conVentas = montos.filterValues { it.signum() > 0 }
    val pagado = conVentas.values.fold(BigDecimal.ZERO, BigDecimal::add)
    if (pagado.signum() <= 0) return emptyList()
    return conVentas.entries
        .sortedBy { orden.indexOf(it.key).let { i -> if (i < 0) orden.size else i } }
        .map { (medio, monto) ->
            val parte = monto.divide(pagado, 6, RoundingMode.HALF_UP)
            MedioDePagoVista(medio, monto, parte.movePointRight(2).setScale(0, RoundingMode.HALF_UP).toInt(), parte.toFloat())
        }
}

/**
 * Lo vendido cada día entre todas las sedes: suma las filas que entrega la API (una por día y sede). Solo los días con
 * ventas aparecen, en orden de fecha.
 */
fun totalesPorDia(serie: List<PuntoDeSerieDto>): List<MejorDia> =
    serie.groupBy { it.fecha }.toSortedMap().map { (fecha, filas) ->
        MejorDia(LocalDate.parse(fecha), filas.fold(BigDecimal.ZERO) { suma, fila -> suma + fila.total })
    }

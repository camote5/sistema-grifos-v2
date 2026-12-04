package com.tecsup.grifo.movil.prueba

import com.tecsup.grifo.movil.datos.remoto.ReportesApi
import com.tecsup.grifo.movil.datos.remoto.dto.ComparacionDto
import com.tecsup.grifo.movil.datos.remoto.dto.CombustibleDelReporteDto
import com.tecsup.grifo.movil.datos.remoto.dto.MesDeSedeDto
import com.tecsup.grifo.movil.datos.remoto.dto.MesesDto
import com.tecsup.grifo.movil.datos.remoto.dto.PeriodoInfoDto
import com.tecsup.grifo.movil.datos.remoto.dto.SedeDeMesesDto
import com.tecsup.grifo.movil.datos.remoto.dto.TotalDeSedeDto
import com.tecsup.grifo.movil.datos.remoto.dto.ProductoDelReporteDto
import com.tecsup.grifo.movil.datos.remoto.dto.PuntoDeSerieDto
import com.tecsup.grifo.movil.datos.remoto.dto.ReporteDto
import com.tecsup.grifo.movil.datos.remoto.dto.TotalDeDiaDto
import com.tecsup.grifo.movil.datos.remoto.dto.VariacionDeVolumenDto
import com.tecsup.grifo.movil.datos.remoto.dto.VentasDelReporteDto
import com.tecsup.grifo.movil.datos.remoto.dto.VolumenDto
import java.math.BigDecimal

/** API de reportes simulada: guarda cada consulta (tipo y parámetros) y responde lo que diga cada prueba. */
class ReportesApiFalsa : ReportesApi {
    /** Cada consulta como "diario|2026-11-26|null", "semanal|2026-W48|1", "mensual|2026-11|null" o "serie|desde|hasta|estacion". */
    val consultas = mutableListOf<String>()
    var reporte: (String, String, Int?) -> ReporteDto = { tipo, clave, estacion -> reporteDePrueba(tipo, clave, estacion) }
    var serie: (String, String, Int?) -> List<PuntoDeSerieDto> = { _, _, _ -> emptyList() }
    /** Si una prueba pone una compuerta para una consulta (con el texto de [consultas]), esa consulta espera a que se complete. */
    val compuertas = mutableMapOf<String, kotlinx.coroutines.CompletableDeferred<Unit>>()

    override suspend fun diario(fecha: String, estacionId: Int?): ReporteDto = consultar("diario", fecha, estacionId)
    override suspend fun semanal(semana: String, estacionId: Int?): ReporteDto = consultar("semanal", semana, estacionId)
    override suspend fun mensual(mes: String, estacionId: Int?): ReporteDto = consultar("mensual", mes, estacionId)

    /** Como la API: una fila por día con las ventas de todas las estaciones (aquí se suma en la prueba, no en la app). */
    var dias: (String, String, Int?) -> List<TotalDeDiaDto> = { d, h, e ->
        serie.invoke(d, h, e).groupBy { it.fecha }.toSortedMap().map { (fecha, filas) ->
            TotalDeDiaDto(fecha, filas.sumOf { it.ventas }, filas.fold(BigDecimal.ZERO) { a, f -> a + f.total }, emptyList())
        }
    }

    override suspend fun serieDeDias(desde: String, hasta: String, estacionId: Int?): List<TotalDeDiaDto> {
        val consulta = "dias|$desde|$hasta|$estacionId"
        consultas += consulta
        compuertas[consulta]?.await()
        return dias.invoke(desde, hasta, estacionId)
    }

    override suspend fun serie(desde: String, hasta: String, estacionId: Int?): List<PuntoDeSerieDto> {
        val consulta = "serie|$desde|$hasta|$estacionId"
        consultas += consulta
        compuertas[consulta]?.await()
        return serie.invoke(desde, hasta, estacionId)
    }

    /** Ventas por mes y sede (`reportes/meses`); cada consulta se guarda como "meses|2026-01|2026-12|null". */
    var meses: (String, String, String?) -> MesesDto? = { d, h, _ -> MesesDto(d, h) }

    override suspend fun meses(desde: String, hasta: String, sede: String?): MesesDto? {
        val consulta = "meses|$desde|$hasta|$sede"
        consultas += consulta
        compuertas[consulta]?.await()
        return meses.invoke(desde, hasta, sede)
    }

    private suspend fun consultar(tipo: String, clave: String, estacionId: Int?): ReporteDto {
        val consulta = "$tipo|$clave|$estacionId"
        consultas += consulta
        compuertas[consulta]?.await()
        return reporte.invoke(tipo, clave, estacionId)
    }
}

/** Un reporte con 3 ventas por S/ 264.00; el tipo y la clave llegan como los pidió la app. */
fun reporteDePrueba(
    tipo: String = "SEMANAL", clave: String = "2026-W48", estacionId: Int? = null,
    cantidad: Long = 3, total: String = "264.00", variacion: String? = "6.2", anuladas: Long = 0,
    ticket: String? = "88.00", volumenes: List<VolumenDto> = listOf(VolumenDto("GAL", BigDecimal("16.000"))),
    variacionGalones: String? = "3.1",
    volumenesAnterior: List<VolumenDto> = listOf(VolumenDto("GAL", BigDecimal("15.000"))),
    variacionPorUnidad: List<VariacionDeVolumenDto> = listOf(VariacionDeVolumenDto("GAL", BigDecimal("3.1"))),
) = ReporteDto(
    periodo = PeriodoInfoDto(tipo.uppercase(), clave, "2026-11-23", "2026-11-29", estacionId, null),
    ventas = VentasDelReporteDto(cantidad, anuladas, BigDecimal(total),
        mapOf("EFECTIVO" to BigDecimal("231.00"), "TARJETA" to BigDecimal("33.00"), "BILLETERA" to BigDecimal.ZERO, "CREDITO" to BigDecimal.ZERO),
        mapOf("BOLETA" to BigDecimal("198.00"), "FACTURA" to BigDecimal("66.00")), ticket?.let { BigDecimal(it) }),
    comparacion = ComparacionDto("2026-W47", 5, BigDecimal("248.00"), BigDecimal("15.000"), variacion?.let { BigDecimal(it) },
        variacionGalones?.let { BigDecimal(it) }, volumenesAnterior, variacionPorUnidad),
    combustible = CombustibleDelReporteDto(BigDecimal("16.000"),
        listOf(ProductoDelReporteDto("G90", "Gasohol 90", BigDecimal("16.000"), BigDecimal("264.00"), "GAL")), volumenes),
)

fun puntoDeSerie(fecha: String, estacionId: Int, codigo: String, ventas: Long, total: String) =
    PuntoDeSerieDto(fecha, estacionId, codigo, ventas, BigDecimal(total), listOf(VolumenDto("GAL", BigDecimal("10.000"))))

val SEDES_DE_PRUEBA = listOf(SedeDeMesesDto(1, "E01", "Estación principal"), SedeDeMesesDto(2, "E02", "Sede Norte"))

/** Una fila de mes × sede de `reportes/meses`. */
fun mesDeSede(mes: String, sedeId: Int, total: String, ventas: Long = 10, ticket: String? = null) =
    MesDeSedeDto(mes, sedeId, if (sedeId == 1) "E01" else "E02", ventas, BigDecimal(total), ticket?.let { BigDecimal(it) },
        listOf(VolumenDto("GAL", BigDecimal("100.0"))))

fun totalDeSede(sedeId: Int, total: String, ventas: Long = 10, ticket: String? = null) =
    TotalDeSedeDto(sedeId, if (sedeId == 1) "E01" else "E02", ventas, BigDecimal(total), ticket?.let { BigDecimal(it) })

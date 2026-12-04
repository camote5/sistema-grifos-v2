package com.tecsup.grifo.movil.datos

import com.tecsup.grifo.movil.datos.local.AlmacenSesion
import com.tecsup.grifo.movil.datos.remoto.ReportesApi
import com.google.gson.JsonParseException
import com.tecsup.grifo.movil.datos.remoto.dto.MesesDto
import com.tecsup.grifo.movil.datos.remoto.dto.PuntoDeSerieDto
import com.tecsup.grifo.movil.datos.remoto.dto.ReporteDto
import com.tecsup.grifo.movil.datos.remoto.dto.TotalDeDiaDto
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

/** Reportes de ventas por período y la serie por día, para las estadísticas del dueño. */
class ReportesRepository(
    private val api: ReportesApi,
    private val almacen: AlmacenSesion,
    private val control: ControlDeSesion = ControlDeSesion(),
) {

    /** El reporte del período, de una estación o (sin estacionId) de toda la empresa. */
    suspend fun reporte(periodo: PeriodoDeVentas, estacionId: Int?): Resultado<ReporteDto> = llamarApi(almacen, control) {
        when (periodo) {
            is PeriodoDeVentas.Dia -> api.diario(periodo.parametro(), estacionId)
            is PeriodoDeVentas.Semana -> api.semanal(periodo.parametro(), estacionId)
            is PeriodoDeVentas.Mes -> api.mensual(periodo.parametro(), estacionId)
        }
    }

    /** Lo vendido cada día entre todas las estaciones (o la elegida); el total por día lo da la API. */
    suspend fun totalesPorDia(desde: LocalDate, hasta: LocalDate, estacionId: Int?): Resultado<List<TotalDeDiaDto>> =
        llamarApi(almacen, control) { api.serieDeDias(desde.toString(), hasta.toString(), estacionId) }

    /** Lo vendido cada día en cada estación, solo los días con ventas. Con 422 la API explica el rango no válido. */
    suspend fun serie(desde: LocalDate, hasta: LocalDate, estacionId: Int?): Resultado<List<PuntoDeSerieDto>> =
        llamarApi(almacen, control) { api.serie(desde.toString(), hasta.toString(), estacionId) }

    /**
     * Ventas por mes y sede entre dos meses (hasta 24), con el total del rango por sede (de la API). Un cuerpo vacío o
     * ilegible es un Fallo; las filas incompletas se descartan. Fallo.codigo dice si la ruta aún no existe (404 o 403).
     */
    suspend fun meses(desde: YearMonth, hasta: YearMonth, sede: String? = null): Resultado<MesesDto> = try {
        when (val r = llamarApi(almacen, control) { api.meses(desde.toString(), hasta.toString(), sede) }) {
            is Resultado.Exito -> r.dato?.let { Resultado.Exito(it.normalizado()) } ?: Resultado.Fallo(ErrorCarga.DESCONOCIDO)
            is Resultado.Fallo -> r
        }
    } catch (error: JsonParseException) {
        Resultado.Fallo(ErrorCarga.DESCONOCIDO)
    } catch (error: IllegalStateException) {
        Resultado.Fallo(ErrorCarga.DESCONOCIDO)
    } catch (error: NullPointerException) {
        Resultado.Fallo(ErrorCarga.DESCONOCIDO)
    }
}

/** Gson deja en null lo que falta aunque el tipo no lo permita: se quitan las filas sin sus cifras. */
@Suppress("USELESS_CAST", "SENSELESS_COMPARISON")
internal fun MesesDto.normalizado(): MesesDto = copy(
    sedes = (sedes as List<com.tecsup.grifo.movil.datos.remoto.dto.SedeDeMesesDto?>?).orEmpty().filterNotNull()
        .filter { (it.codigo as String?) != null },
    meses = (meses as List<com.tecsup.grifo.movil.datos.remoto.dto.MesDeSedeDto?>?).orEmpty().filterNotNull()
        .filter { (it.mes as String?) != null && (it.total as BigDecimal?) != null },
    totalesPorSede = (totalesPorSede as List<com.tecsup.grifo.movil.datos.remoto.dto.TotalDeSedeDto?>?).orEmpty().filterNotNull()
        .filter { (it.total as BigDecimal?) != null },
)

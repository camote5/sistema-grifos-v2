package com.tecsup.grifo.movil.datos

import com.tecsup.grifo.movil.datos.local.AlmacenSesion
import com.tecsup.grifo.movil.datos.remoto.ReportesApi
import com.tecsup.grifo.movil.datos.remoto.dto.PuntoDeSerieDto
import com.tecsup.grifo.movil.datos.remoto.dto.ReporteDto
import com.tecsup.grifo.movil.datos.remoto.dto.TotalDeDiaDto
import java.time.LocalDate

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
}

package com.tecsup.grifo.movil.datos

import com.tecsup.grifo.movil.datos.local.AlmacenSesion
import com.tecsup.grifo.movil.datos.remoto.EstacionesApi
import com.tecsup.grifo.movil.datos.remoto.MonitoreoApi
import com.tecsup.grifo.movil.datos.remoto.dto.BloqueoRequest
import com.tecsup.grifo.movil.datos.remoto.dto.EstacionEnVivoDto
import com.tecsup.grifo.movil.datos.remoto.dto.ResumenEjecutivoDto

/** Monitoreo en vivo y bloqueo de emergencia de las estaciones (app del dueño). */
class MonitoreoRepository(
    private val api: MonitoreoApi,
    private val estaciones: EstacionesApi,
    private val almacen: AlmacenSesion,
) {

    suspend fun resumen(): Resultado<ResumenEjecutivoDto> = llamarApi(almacen) { api.resumen() }

    suspend fun estacion(id: Int): Resultado<EstacionEnVivoDto> = llamarApi(almacen) { api.estacion(id) }

    suspend fun cambiarBloqueo(estacionId: Int, bloquear: Boolean, motivo: String?): Resultado<Unit> =
        llamarApi(almacen) { estaciones.bloqueo(estacionId, BloqueoRequest(bloquear, motivo)); Unit }
}

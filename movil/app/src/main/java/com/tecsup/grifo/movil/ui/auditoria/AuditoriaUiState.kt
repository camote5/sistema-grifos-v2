package com.tecsup.grifo.movil.ui.auditoria

import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.remoto.dto.ResumenEjecutivoDto
import com.tecsup.grifo.movil.datos.remoto.dto.VentaRecienteDto

data class AuditoriaUiState(
    val cargando: Boolean = true,
    val actualizando: Boolean = false,
    val resumen: ResumenEjecutivoDto? = null,
    val error: ErrorCarga? = null,
) {
    /** Las últimas ventas de todas las estaciones con el código de la estación, la más reciente primero. */
    val ventas: List<Pair<String, VentaRecienteDto>>
        get() = resumen?.detalle.orEmpty().flatMap { e -> e.ultimasVentas.map { e.codigo to it } }.sortedByDescending { it.second.fechaHora }

    val datosDesactualizados: Boolean get() = resumen != null && error != null
}

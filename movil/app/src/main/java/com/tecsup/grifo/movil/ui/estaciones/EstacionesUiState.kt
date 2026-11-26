package com.tecsup.grifo.movil.ui.estaciones

import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.remoto.dto.EstacionEnVivoDto
import com.tecsup.grifo.movil.datos.remoto.dto.ResumenEjecutivoDto

data class EstacionesUiState(
    val cargando: Boolean = true,
    val actualizando: Boolean = false,
    val resumen: ResumenEjecutivoDto? = null,
    val error: ErrorCarga? = null,
) {
    val estaciones: List<EstacionEnVivoDto> get() = resumen?.detalle.orEmpty()
    val datosDesactualizados: Boolean get() = resumen != null && error != null
}

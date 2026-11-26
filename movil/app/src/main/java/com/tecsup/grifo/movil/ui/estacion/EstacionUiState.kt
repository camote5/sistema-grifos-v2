package com.tecsup.grifo.movil.ui.estacion

import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.remoto.dto.EstacionEnVivoDto

/** Si la última consulta falló (error != null) y hay datos, son los anteriores: la pantalla debe decirlo. */
data class EstacionUiState(
    val cargando: Boolean = true,
    val datos: EstacionEnVivoDto? = null,
    val error: ErrorCarga? = null,
) {
    val datosDesactualizados: Boolean get() = datos != null && error != null
}

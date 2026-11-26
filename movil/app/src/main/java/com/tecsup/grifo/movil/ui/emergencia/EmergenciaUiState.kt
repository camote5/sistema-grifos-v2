package com.tecsup.grifo.movil.ui.emergencia

import androidx.annotation.StringRes
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.remoto.dto.ResumenEjecutivoDto

/** El estado de una sede: operando o bloqueada con su motivo. */
data class SedeEmergencia(val id: Int, val codigo: String, val nombre: String, val bloqueada: Boolean, val motivo: String?)

/**
 * El diálogo de bloquear (con motivo) o desbloquear una sede. error es un texto de la app; mensajeApi, el de la API
 * tal cual. Mientras enviando es true no se acepta otro envío.
 */
data class DialogoBloqueo(
    val estacionId: Int,
    val codigo: String,
    val nombre: String,
    val bloquear: Boolean,
    @StringRes val error: Int? = null,
    val mensajeApi: String? = null,
    val enviando: Boolean = false,
)

data class EmergenciaUiState(
    val cargando: Boolean = true,
    val actualizando: Boolean = false,
    val resumen: ResumenEjecutivoDto? = null,
    val error: ErrorCarga? = null,
    val dialogo: DialogoBloqueo? = null,
    @StringRes val mensaje: Int? = null,
) {
    val sedes: List<SedeEmergencia>
        get() = resumen?.detalle.orEmpty().map { SedeEmergencia(it.estacionId, it.codigo, it.nombre, it.bloqueada, it.bloqueoMotivo) }

    val datosDesactualizados: Boolean get() = resumen != null && error != null

    /** El vacío solo se muestra con datos al día: con la red caída se muestra el aviso de datos viejos. */
    val mostrarVacio: Boolean get() = resumen != null && sedes.isEmpty() && !datosDesactualizados
}

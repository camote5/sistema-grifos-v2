package com.tecsup.grifo.movil.ui.despachos

import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.PuestoTrabajo
import com.tecsup.grifo.movil.datos.remoto.DespachoDto
import com.tecsup.grifo.movil.datos.remoto.MangueraDto
import java.math.BigDecimal

data class DespachosUiState(
    val cargando: Boolean = true,
    val puesto: PuestoTrabajo? = null,
    val mangueras: List<MangueraDto> = emptyList(),
    val mangueraElegida: Int? = null,
    val galonesTexto: String = "",
    val enviando: Boolean = false,
    /** uuid del envío que falló por la red: Reintentar lo reusa para que la API no duplique. */
    val uuidPendiente: String? = null,
    val confirmacion: DespachoDto? = null,
    val mensajeApi: String? = null,
    val error: ErrorCarga? = null,
    val deHoy: List<DespachoDto> = emptyList(),
) {
    val galones: BigDecimal? get() = galonesValidos(galonesTexto)
    val galonesInvalidos: Boolean get() = galonesTexto.isNotBlank() && galones == null
    val puedeRegistrar: Boolean get() = !enviando && mangueraElegida != null && galones != null

    companion object {
        /** Lo mismo que acepta la API: mayor que cero, hasta 5 enteros y 3 decimales. */
        val MAXIMO = BigDecimal("99999.999")

        fun galonesValidos(texto: String): BigDecimal? {
            val numero = texto.trim().replace(',', '.').toBigDecimalOrNull() ?: return null
            return numero.takeIf { it.signum() > 0 && it.scale() <= 3 && it <= MAXIMO }
        }
    }
}

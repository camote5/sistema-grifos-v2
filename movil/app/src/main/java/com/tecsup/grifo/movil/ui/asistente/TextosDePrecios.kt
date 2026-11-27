package com.tecsup.grifo.movil.ui.asistente

import android.content.res.Resources
import androidx.annotation.StringRes
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.remoto.dto.PanoramaDto
import com.tecsup.grifo.movil.datos.remoto.dto.PronosticoDto
import com.tecsup.grifo.movil.ui.componentes.Formato
import java.math.BigDecimal

/**
 * Qué texto mostrar, decidido sin Android para probarlo en JVM: un recurso (cadena o plural, si trae cantidad) y sus
 * argumentos. La pantalla solo lo resuelve; no arma textos con los datos de la API por su cuenta.
 */
class Texto(@StringRes val id: Int, val cantidad: Int? = null, val args: List<Any> = emptyList()) {
    fun resolver(r: Resources): String =
        if (cantidad != null) r.getQuantityString(id, cantidad, *args.toTypedArray()) else r.getString(id, *args.toTypedArray())
}

/** El porcentaje de acierto solo se dice si la API lo manda junto con los aciertos y las listas repasadas. */
fun lineaDeHistorial(p: PronosticoDto): Texto = when (val h = p.historial) {
    is HistorialDelArbol.Suficiente ->
        Texto(R.plurals.pronostico_acierto, h.repasadas, listOf(h.aciertos, h.repasadas, h.porcentaje.stripTrailingZeros().toPlainString()))
    HistorialDelArbol.Insuficiente -> Texto(R.string.pronostico_sin_historial)
}

/** La gravedad se dice con texto además del color; una gravedad desconocida o ausente es un «Aviso» neutro. */
@StringRes
fun etiquetaDeGravedad(gravedad: String?): Int = when (gravedad?.uppercase()) {
    "ALTA" -> R.string.alerta_etiqueta_alta
    "MEDIA" -> R.string.alerta_etiqueta_media
    "BAJA" -> R.string.alerta_etiqueta_baja
    else -> R.string.alerta_etiqueta_neutra
}

@StringRes
fun estadoDeCondicion(cumple: Boolean?): Int = when (cumple) {
    true -> R.string.pronostico_se_cumple
    false -> R.string.pronostico_no_se_cumple
    null -> R.string.pronostico_sin_dato
}

/** Null si el panorama está al día; con la hora del dato (hora de Lima) o, si no llega, un texto de respaldo. */
fun avisoDeDesactualizado(p: PanoramaDto): Texto? {
    if (!p.desactualizado) return null
    val hora = horaDeLima(p.generadoEn) ?: return Texto(R.string.precios_dato_desactualizado)
    return Texto(R.string.precios_dato_de, args = listOf(hora))
}

/** El rango esperado de cambio; sin producto no queda un sujeto colgando. Null si falta un extremo. */
fun textoDelRango(p: PronosticoDto): Texto? {
    val minimo = p.rangoMin ?: return null
    val maximo = p.rangoMax ?: return null
    val producto = p.productoDelRango?.takeIf { it.isNotBlank() }
    return if (producto != null) Texto(R.string.pronostico_rango, args = listOf(producto, conSigno(minimo), conSigno(maximo)))
    else Texto(R.string.pronostico_rango_sin_producto, args = listOf(conSigno(minimo), conSigno(maximo)))
}

/** «+ S/ 0.30»: solo el signo y el formato; el monto llega calculado. */
fun conSigno(monto: BigDecimal): String =
    (if (monto.signum() > 0) "+ " else if (monto.signum() < 0) "− " else "") + Formato.soles(monto.abs())

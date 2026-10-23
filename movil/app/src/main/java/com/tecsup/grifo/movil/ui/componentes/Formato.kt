package com.tecsup.grifo.movil.ui.componentes

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/** Montos y fechas como en el prototipo: S/ 48,520.00 · 2,693.30 gal · 20/10/2026 10:42:08. */
object Formato {

    private val simbolos = DecimalFormatSymbols(Locale.US)
    private val dosDecimales = DecimalFormat("#,##0.00", simbolos)

    fun soles(monto: BigDecimal?): String = "S/ " + dosDecimales.format(monto ?: BigDecimal.ZERO)

    fun galones(galones: BigDecimal?): String = dosDecimales.format(galones ?: BigDecimal.ZERO) + " gal"

    fun galonesEnteros(galones: BigDecimal?): String =
        DecimalFormat("#,##0", simbolos).format(galones ?: BigDecimal.ZERO)

    fun porcentaje(valor: BigDecimal?): String = (valor ?: BigDecimal.ZERO).setScale(0, RoundingMode.HALF_UP).toPlainString() + "%"

    /** "2026-10-20T10:42:08-05:00" → "20/10/2026 10:42:08". La API ya lo envía en hora de Lima. */
    fun fechaHora(iso: String?): String =
        if (iso != null && iso.length >= 19) "${iso.substring(8, 10)}/${iso.substring(5, 7)}/${iso.substring(0, 4)} ${iso.substring(11, 19)}"
        else ""

    fun medioDePago(medio: String?): String = when (medio) {
        "EFECTIVO" -> "Efectivo"
        "TARJETA" -> "Tarjeta"
        "BILLETERA" -> "Billetera digital"
        "CREDITO" -> "Crédito"
        "MIXTO" -> "Mixto"
        else -> medio.orEmpty()
    }

    fun rol(rol: String): String = when (rol) {
        "DUENO" -> "Dueño"
        "ADMIN" -> "Administrador"
        else -> rol
    }

    fun iniciales(nombre: String): String =
        nombre.split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }
}

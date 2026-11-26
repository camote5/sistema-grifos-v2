package com.tecsup.grifo.movil.ui.componentes

import android.content.res.Resources
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.RotuloDePeriodo
import com.tecsup.grifo.movil.datos.remoto.dto.VolumenDto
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

    /** Un precio o una diferencia de precio sin el símbolo: 17.30 · 1,017.30. */
    fun precio(monto: BigDecimal?): String = dosDecimales.format(monto ?: BigDecimal.ZERO)

    fun galones(galones: BigDecimal?): String = dosDecimales.format(galones ?: BigDecimal.ZERO) + " gal"

    fun galonesEnteros(galones: BigDecimal?): String =
        DecimalFormat("#,##0", simbolos).format(galones ?: BigDecimal.ZERO)

    /** Símbolo de la unidad de venta: "GAL" → gal, "L" → L, "M3" → m³. Sin unidad, galón. */
    fun unidad(codigo: String?): String = when (codigo) {
        "L" -> "L"
        "M3" -> "m³"
        else -> "gal"
    }

    /** Nombre de la unidad para un mensaje: "por galón", "por litro", "por m³". */
    fun nombreDeUnidad(codigo: String?): String = when (codigo) {
        "L" -> "litro"
        "M3" -> "m³"
        else -> "galón"
    }

    /**
     * Totales por unidad, que no se suman entre sí: "1,024.80 gal · 35.20 m³". Si la API no trae el
     * desglose (versión anterior), muestra los galones como antes.
     */
    fun volumenes(lista: List<VolumenDto>?, galones: BigDecimal?): String =
        if (lista.isNullOrEmpty()) galones(galones)
        else lista.joinToString(" · ") { dosDecimales.format(it.cantidad) + " " + unidad(it.unidad) }

    fun porcentaje(valor: BigDecimal?): String = (valor ?: BigDecimal.ZERO).setScale(0, RoundingMode.HALF_UP).toPlainString() + "%"

    /** "2026-10-20T10:42:08-05:00" → "20/10/2026 10:42:08". La API ya lo envía en hora de Lima. */
    fun fechaHora(iso: String?): String =
        if (iso != null && iso.length >= 19) "${iso.substring(8, 10)}/${iso.substring(5, 7)}/${iso.substring(0, 4)} ${iso.substring(11, 19)}"
        else ""

    /** "2026-11-19T06:10:00-05:00" → "19/11". */
    fun diaMes(iso: String?): String =
        if (iso != null && iso.length >= 10) "${iso.substring(8, 10)}/${iso.substring(5, 7)}" else ""

    private val MESES = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")

    /** "25 nov", para los extremos de un gráfico. */
    fun diaYMes(fecha: java.time.OffsetDateTime): String = "${fecha.dayOfMonth} ${MESES[fecha.monthValue - 1]}"

    /** "23 nov", para los extremos del eje de un gráfico por día. */
    fun diaMesCorto(r: Resources, fecha: java.time.LocalDate): String =
        "${fecha.dayOfMonth} ${r.getStringArray(R.array.meses_cortos)[fecha.monthValue - 1]}"

    /** "sábado 23": el día de la semana y el del mes. */
    fun diaDeSemana(r: Resources, fecha: java.time.LocalDate): String =
        "${r.getStringArray(R.array.dias_semana)[fecha.dayOfWeek.value - 1]} ${fecha.dayOfMonth}"

    /** "J", "V", "S"...: la inicial del día de la semana, para el eje de las barras de la semana. */
    fun inicialDeDia(r: Resources, fecha: java.time.LocalDate): String =
        r.getStringArray(R.array.dias_semana)[fecha.dayOfWeek.value - 1].first().uppercase()

    fun comprobante(r: Resources, tipo: String?): String = when (tipo) {
        "BOLETA" -> r.getString(R.string.comprobante_boleta)
        "FACTURA" -> r.getString(R.string.comprobante_factura)
        else -> tipo.orEmpty()
    }

    /** El rótulo de un período escrito con los recursos: «Hoy», «Semana del 23 al 29 de nov», «Noviembre 2026». */
    fun rotulo(r: Resources, rotulo: RotuloDePeriodo): String {
        val cortos = r.getStringArray(R.array.meses_cortos)
        return when (rotulo) {
            RotuloDePeriodo.Hoy -> r.getString(R.string.rotulo_hoy)
            RotuloDePeriodo.Ayer -> r.getString(R.string.rotulo_ayer)
            is RotuloDePeriodo.DiaSuelto -> r.getString(R.string.rotulo_dia, rotulo.fecha.dayOfMonth, cortos[rotulo.fecha.monthValue - 1])
            is RotuloDePeriodo.DeMes -> r.getString(R.string.rotulo_mes, r.getStringArray(R.array.meses)[rotulo.mes - 1], rotulo.anio)
            is RotuloDePeriodo.DeSemana -> {
                val d = rotulo.desde; val h = rotulo.hasta
                when {
                    d.year != h.year -> r.getString(R.string.rotulo_semana_dos_anios, d.dayOfMonth, cortos[d.monthValue - 1], d.year,
                        h.dayOfMonth, cortos[h.monthValue - 1], h.year)
                    d.month != h.month -> r.getString(R.string.rotulo_semana_dos_meses, d.dayOfMonth, cortos[d.monthValue - 1],
                        h.dayOfMonth, cortos[h.monthValue - 1])
                    else -> r.getString(R.string.rotulo_semana_un_mes, d.dayOfMonth, h.dayOfMonth, cortos[h.monthValue - 1])
                }
            }
        }
    }

    /** Un instante en hora de Lima: "14:05". */
    fun horaMinuto(instante: java.time.Instant): String =
        java.time.format.DateTimeFormatter.ofPattern("HH:mm").format(instante.atZone(java.time.ZoneId.of("America/Lima")))

    /** "2026-10-20T10:42:08-05:00" → "10:42:08". */
    fun hora(iso: String?): String = if (iso != null && iso.length >= 19) iso.substring(11, 19) else ""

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

package com.tecsup.grifo.movil.ui.componentes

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
    fun diaMesCorto(fecha: java.time.LocalDate): String = "${fecha.dayOfMonth} ${MESES[fecha.monthValue - 1]}"

    private val DIAS = listOf("lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo")

    /** "sábado 23": el día de la semana y el del mes. */
    fun diaDeSemana(fecha: java.time.LocalDate): String = "${DIAS[fecha.dayOfWeek.value - 1]} ${fecha.dayOfMonth}"

    /** "J", "V", "S"...: la inicial del día de la semana, para el eje de las barras de la semana. */
    fun inicialDeDia(fecha: java.time.LocalDate): String = DIAS[fecha.dayOfWeek.value - 1].first().uppercase()

    fun comprobante(tipo: String?): String = when (tipo) {
        "BOLETA" -> "Boleta"
        "FACTURA" -> "Factura"
        else -> tipo.orEmpty()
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

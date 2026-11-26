package com.tecsup.grifo.movil.datos

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoField
import java.time.temporal.IsoFields

/**
 * Un período de las estadísticas de ventas, como los entiende la API: un día, una semana ISO (de lunes a domingo) o
 * un mes. Las fechas son de Lima. desde() y hasta() son inclusivas.
 */
sealed interface PeriodoDeVentas {

    /** El valor del parámetro de su endpoint: fecha=2026-11-26, semana=2026-W48 o mes=2026-11. */
    fun parametro(): String

    /** Texto corto para guardarlo en el estado de la pantalla: D:2026-11-26, S:2026-48 o M:2026-11. */
    fun codigo(): String

    fun desde(): LocalDate
    fun hasta(): LocalDate
    fun anterior(): PeriodoDeVentas
    fun siguiente(): PeriodoDeVentas

    /** «Hoy», «Semana del 23 al 29 de nov» o «Noviembre 2026». */
    fun rotulo(hoy: LocalDate = hoyEnLima()): String

    /** Un período es futuro si empieza después de hoy: el que contiene a hoy no lo es. */
    fun esFuturo(hoy: LocalDate): Boolean = desde().isAfter(hoy)

    /** Se puede pasar al siguiente solo si este ya no es futuro. */
    fun puedeAvanzar(hoy: LocalDate): Boolean = !siguiente().esFuturo(hoy)

    data class Dia(val fecha: LocalDate) : PeriodoDeVentas {
        override fun parametro() = fecha.toString()
        override fun codigo() = "D:$fecha"
        override fun desde() = fecha
        override fun hasta() = fecha
        override fun anterior() = Dia(fecha.minusDays(1))
        override fun siguiente() = Dia(fecha.plusDays(1))
        override fun rotulo(hoy: LocalDate) = when (fecha) {
            hoy -> "Hoy"
            hoy.minusDays(1) -> "Ayer"
            else -> "${fecha.dayOfMonth} de ${MESES_CORTOS[fecha.monthValue - 1]}"
        }
    }

    /** numero es el número de semana ISO del año ISO anio (2026-W53 acaba en enero de 2027). */
    data class Semana(val anio: Int, val numero: Int) : PeriodoDeVentas {
        override fun parametro() = "$anio-W${numero.toString().padStart(2, '0')}"
        override fun codigo() = "S:$anio-$numero"
        override fun desde(): LocalDate = LocalDate.of(anio, 1, 4)
            .with(IsoFields.WEEK_OF_WEEK_BASED_YEAR, numero.toLong()).with(ChronoField.DAY_OF_WEEK, DayOfWeek.MONDAY.value.toLong())
        override fun hasta(): LocalDate = desde().plusDays(6)
        override fun anterior() = de(desde().minusWeeks(1))
        override fun siguiente() = de(desde().plusWeeks(1))
        override fun rotulo(hoy: LocalDate): String {
            val d = desde(); val h = hasta()
            return when {
                d.year != h.year -> "Semana del ${d.dayOfMonth} ${MESES_CORTOS[d.monthValue - 1]} ${d.year} al ${h.dayOfMonth} ${MESES_CORTOS[h.monthValue - 1]} ${h.year}"
                d.month != h.month -> "Semana del ${d.dayOfMonth} ${MESES_CORTOS[d.monthValue - 1]} al ${h.dayOfMonth} ${MESES_CORTOS[h.monthValue - 1]}"
                else -> "Semana del ${d.dayOfMonth} al ${h.dayOfMonth} de ${MESES_CORTOS[h.monthValue - 1]}"
            }
        }

        companion object {
            /** La semana ISO que contiene a la fecha. */
            fun de(fecha: LocalDate) = Semana(fecha.get(IsoFields.WEEK_BASED_YEAR), fecha.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))
        }
    }

    data class Mes(val anio: Int, val mes: Int) : PeriodoDeVentas {
        override fun parametro() = "$anio-${mes.toString().padStart(2, '0')}"
        override fun codigo() = "M:$anio-$mes"
        override fun desde(): LocalDate = LocalDate.of(anio, mes, 1)
        override fun hasta(): LocalDate = desde().plusMonths(1).minusDays(1)
        override fun anterior() = de(desde().minusMonths(1))
        override fun siguiente() = de(desde().plusMonths(1))
        override fun rotulo(hoy: LocalDate) = "${MESES[mes - 1]} $anio"

        companion object {
            fun de(fecha: LocalDate) = Mes(fecha.year, fecha.monthValue)
        }
    }

    companion object {
        private val LIMA: ZoneId = ZoneId.of("America/Lima")
        private val MESES_CORTOS = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")
        private val MESES = listOf("Enero", "Febrero", "Marzo", "Abril", "Mayo", "Junio", "Julio", "Agosto", "Septiembre",
            "Octubre", "Noviembre", "Diciembre")

        fun hoyEnLima(): LocalDate = LocalDate.now(LIMA)

        /** Lo inverso de codigo(); null si no se entiende (un estado guardado viejo o dañado). */
        fun deCodigo(codigo: String?): PeriodoDeVentas? = try {
            val valor = codigo?.substringAfter(':').orEmpty()
            when (codigo?.firstOrNull()) {
                'D' -> Dia(LocalDate.parse(valor))
                'S' -> valor.split('-').let { Semana(it[0].toInt(), it[1].toInt()) }.also { it.desde() }
                'M' -> valor.split('-').let { Mes(it[0].toInt(), it[1].toInt()) }.also { it.desde() }
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }
}

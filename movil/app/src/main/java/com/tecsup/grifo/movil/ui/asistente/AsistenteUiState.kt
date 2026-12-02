package com.tecsup.grifo.movil.ui.asistente

import com.tecsup.grifo.movil.datos.remoto.BloqueDto
import com.tecsup.grifo.movil.datos.remoto.SugerenciaDto
import com.tecsup.grifo.movil.datos.remoto.dto.AlertaDto
import com.tecsup.grifo.movil.datos.remoto.dto.PanoramaDto
import com.tecsup.grifo.movil.datos.remoto.dto.PronosticoDto
import java.math.BigDecimal

/**
 * Un mensaje del chat. verificado: la respuesta salió de los números del sistema. bloques: la respuesta con estructura
 * (si el asistente la envía, es lo que se dibuja en vez del texto); resumen: la frase de la IA sobre los bloques.
 */
data class Mensaje(
    val deUsuario: Boolean,
    val texto: String,
    val verificado: Boolean = false,
    val bloques: List<Bloque> = emptyList(),
    val resumen: String? = null,
    /** Lo escribió el asistente por iniciativa propia (4.28): no responde a ninguna pregunta. */
    val aviso: Boolean = false,
    /** Con qué consulta se pide el detalle de un aviso. */
    val seguir: Seguimiento? = null,
    /** La hora del mensaje guardado (ISO con desfase); la de una novedad es cuándo pasó. */
    val cuando: String? = null,
    /** La pantalla de la app donde se atiende lo avisado; null si esa sección solo existe en el panel. */
    val destino: Destino? = null,
    /** Preguntas a un toque que propone la respuesta (4.32). */
    val sugerencias: List<Sugerencia> = emptyList(),
)

/** Una pregunta a un toque: el rótulo del botón y la pregunta que envía. */
data class Sugerencia(val texto: String, val pregunta: String)

/** Las sugerencias tal como llegan, sin las incompletas. */
fun List<SugerenciaDto?>?.limpias(): List<Sugerencia> = orEmpty().filterNotNull().mapNotNull { s ->
    val texto = s.texto?.trim().orEmpty()
    val pregunta = s.pregunta?.trim().orEmpty()
    if (texto.isEmpty() || pregunta.isEmpty()) null else Sugerencia(texto, pregunta)
}

/**
 * A qué pantalla de la app lleva un aviso, según la sección que nombra el asistente («destino», 4.28). Las secciones
 * que solo tiene el panel del administrador (cajas, personal, solicitudes…) no llevan a ninguna.
 */
enum class Destino {
    VENTAS, PRECIOS, ESTACIONES;

    companion object {
        fun de(seccion: String?): Destino? = when (seccion) {
            "comprobantes" -> VENTAS
            "combustibles" -> PRECIOS
            "tanques", "estaciones" -> ESTACIONES
            else -> null
        }
    }
}

/** La consulta con la que sigue la conversación desde un aviso; la pantalla pone el texto del botón y la pregunta. */
enum class Seguimiento {
    CAJAS, MERMA, PRECIOS, SUNAT;

    companion object {
        fun de(herramienta: String?): Seguimiento? = when (herramienta) {
            "cajas" -> CAJAS
            "merma" -> MERMA
            "precios" -> PRECIOS
            "envios_sunat" -> SUNAT
            else -> null
        }
    }
}

data class Bloque(val titulo: String, val grupos: List<Grupo>, val nota: String?)

data class Grupo(val titulo: String?, val renglones: List<String>)

/** Los bloques tal como llegan, sin lo vacío: un grupo sin renglones o un bloque sin título no se dibujan. */
fun List<BloqueDto?>?.limpios(): List<Bloque> = orEmpty().filterNotNull().mapNotNull { b ->
    val titulo = b.titulo?.trim().orEmpty()
    if (titulo.isEmpty()) return@mapNotNull null
    val grupos = b.grupos.orEmpty().filterNotNull().mapNotNull { g ->
        val renglones = g.renglones.orEmpty().filterNotNull().filter { it.isNotBlank() }
        if (renglones.isEmpty()) null else Grupo(g.titulo?.takeIf { it.isNotBlank() }, renglones)
    }
    Bloque(titulo, grupos, b.nota?.takeIf { it.isNotBlank() })
}

data class AsistenteUiState(
    val mensajes: List<Mensaje> = emptyList(),
    val pregunta: String = "",
    val pensando: Boolean = false,
    val sesionVencida: Boolean = false,
    /** Quedan turnos más viejos en el historial que el asistente guarda. */
    val hayMas: Boolean = false,
    val cargandoAnteriores: Boolean = false,
    /** Las alertas de precios y el pronóstico que se dibujan sobre el chat. */
    val precios: EstadoDePrecios = EstadoDePrecios.Cargando,
) {
    val puedeEnviar: Boolean get() = pregunta.isNotBlank() && !pensando
}

/** Cargando: aún no se sabe y no se dibuja nada. NoDisponible: sin tarjetas y una línea que lo dice, sin error. */
sealed interface EstadoDePrecios {
    data object Cargando : EstadoDePrecios
    data object NoDisponible : EstadoDePrecios
    data class Disponible(val panorama: PanoramaDto) : EstadoDePrecios
}

/** Lo que se puede decir del acierto del árbol: el porcentaje solo se dibuja cuando la API lo da (con historial). */
sealed interface HistorialDelArbol {
    data object Insuficiente : HistorialDelArbol
    data class Suficiente(val aciertos: Int, val repasadas: Int, val porcentaje: BigDecimal) : HistorialDelArbol
}

val PronosticoDto.historial: HistorialDelArbol
    get() = if (aciertoPct != null && aciertos != null && repasadas != null) {
        HistorialDelArbol.Suficiente(aciertos, repasadas, aciertoPct)
    } else HistorialDelArbol.Insuficiente

/** Las alertas que ya retuvieron algo piden revisar Emergencia. */
val AlertaDto.requiereIntervencion: Boolean get() = tipo == "CALCULO_RETENIDO" || tipo == "LISTA_ILEGIBLE"

/** La hora de Lima de un mensaje: «23:10» si es de hoy y «28/11 23:10» si es de otro día; null si no se puede leer. */
fun horaDelMensaje(iso: String?, hoy: java.time.LocalDate = java.time.LocalDate.now(java.time.ZoneId.of("America/Lima"))): String? = try {
    iso?.let {
        val enLima = java.time.OffsetDateTime.parse(it).atZoneSameInstant(java.time.ZoneId.of("America/Lima"))
        val hora = enLima.toLocalTime().toString().take(5)
        if (enLima.toLocalDate() == hoy) hora else "%02d/%02d %s".format(enLima.dayOfMonth, enLima.monthValue, hora)
    }
} catch (e: java.time.format.DateTimeParseException) {
    null
}

/** La hora de Lima («06:10») de un instante ISO con desfase; null si falta o no se puede leer. */
fun horaDeLima(iso: String?): String? = try {
    iso?.let { java.time.OffsetDateTime.parse(it).atZoneSameInstant(java.time.ZoneId.of("America/Lima")).toLocalTime().toString().take(5) }
} catch (e: java.time.format.DateTimeParseException) {
    null
}

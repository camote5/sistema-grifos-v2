package com.tecsup.grifo.movil.ui.asistente

import com.tecsup.grifo.movil.datos.remoto.dto.AlertaDto
import com.tecsup.grifo.movil.datos.remoto.dto.PanoramaDto
import com.tecsup.grifo.movil.datos.remoto.dto.PronosticoDto
import java.math.BigDecimal

/** Un mensaje del chat. verificado: la respuesta salió de los números del sistema. */
data class Mensaje(val deUsuario: Boolean, val texto: String, val verificado: Boolean = false)

data class AsistenteUiState(
    val mensajes: List<Mensaje> = emptyList(),
    val pregunta: String = "",
    val pensando: Boolean = false,
    val sesionVencida: Boolean = false,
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

/** La hora de Lima («06:10») de un instante ISO con desfase; null si falta o no se puede leer. */
fun horaDeLima(iso: String?): String? = try {
    iso?.let { java.time.OffsetDateTime.parse(it).atZoneSameInstant(java.time.ZoneId.of("America/Lima")).toLocalTime().toString().take(5) }
} catch (e: java.time.format.DateTimeParseException) {
    null
}

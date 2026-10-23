package com.tecsup.grifo.movil.ui.asistente

/** Un mensaje del chat. verificado: la respuesta salió de los números del sistema. */
data class Mensaje(val deUsuario: Boolean, val texto: String, val verificado: Boolean = false)

data class AsistenteUiState(
    val mensajes: List<Mensaje> = emptyList(),
    val pregunta: String = "",
    val pensando: Boolean = false,
    val sesionVencida: Boolean = false,
) {
    val puedeEnviar: Boolean get() = pregunta.isNotBlank() && !pensando
}

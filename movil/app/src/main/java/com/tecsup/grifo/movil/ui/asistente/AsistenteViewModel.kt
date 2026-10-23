package com.tecsup.grifo.movil.ui.asistente

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.AsistenteRepository
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.Resultado
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Chat con el asistente. Los textos de error llegan del constructor (strings.xml) para que el
 * ViewModel no dependa de Android y se pruebe en JVM.
 */
class AsistenteViewModel(
    private val asistente: AsistenteRepository,
    private val sinConexion: String,
    private val fallo: String,
) : ViewModel() {

    private val _estado = MutableStateFlow(AsistenteUiState())
    val estado: StateFlow<AsistenteUiState> = _estado.asStateFlow()

    fun escribir(texto: String) = _estado.update { it.copy(pregunta = texto.take(MAXIMO)) }

    fun enviar(texto: String = _estado.value.pregunta) {
        val pregunta = texto.trim()
        if (pregunta.isEmpty() || _estado.value.pensando) return
        _estado.update { it.copy(mensajes = it.mensajes + Mensaje(true, pregunta), pregunta = "", pensando = true) }
        viewModelScope.launch {
            val respuesta = when (val r = asistente.preguntar(pregunta)) {
                is Resultado.Exito -> Mensaje(false, r.dato.respuesta, verificado = true)
                is Resultado.Fallo -> when (r.error) {
                    ErrorCarga.SESION_VENCIDA -> { _estado.update { it.copy(sesionVencida = true) }; return@launch }
                    ErrorCarga.SIN_CONEXION -> Mensaje(false, sinConexion)
                    ErrorCarga.REGLA -> Mensaje(false, r.mensaje ?: fallo)
                    ErrorCarga.DESCONOCIDO -> Mensaje(false, fallo)
                }
            }
            _estado.update { it.copy(mensajes = it.mensajes + respuesta, pensando = false) }
        }
    }

    private companion object {
        const val MAXIMO = 500  // lo que acepta el servicio
    }
}

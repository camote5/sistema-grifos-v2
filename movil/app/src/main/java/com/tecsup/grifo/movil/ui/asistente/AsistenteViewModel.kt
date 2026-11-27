package com.tecsup.grifo.movil.ui.asistente

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.AsistenteRepository
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.PanoramaRepository
import com.tecsup.grifo.movil.datos.Resultado
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.Job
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
    private val panorama: PanoramaRepository,
    private val sinConexion: String,
    private val fallo: String,
    private val ahora: () -> Instant = Instant::now,
) : ViewModel() {

    private val _estado = MutableStateFlow(AsistenteUiState())
    val estado: StateFlow<AsistenteUiState> = _estado.asStateFlow()

    private var cargaDelPanorama: Job? = null
    private var ultimoIntento: Instant? = null

    /**
     * Lo llama la pantalla al entrar y cada pocos segundos mientras se ve: el panorama se pide como mucho una vez por
     * minuto y nunca se cancela una carga en curso. Cualquier fallo (salvo 401) es «no disponible», sin error.
     */
    fun refrescar() {
        val intento = ultimoIntento
        if (cargaDelPanorama?.isActive == true) return
        if (intento != null && Duration.between(intento, ahora()) < PULSO_DEL_PANORAMA) return
        ultimoIntento = ahora()
        cargaDelPanorama = viewModelScope.launch {
            val nuevo = when (val r = panorama.panorama()) {
                is Resultado.Exito -> if (r.dato.disponible) EstadoDePrecios.Disponible(r.dato) else EstadoDePrecios.NoDisponible
                is Resultado.Fallo ->
                    if (r.error == ErrorCarga.SESION_VENCIDA) return@launch _estado.update { it.copy(sesionVencida = true) }
                    else EstadoDePrecios.NoDisponible
            }
            _estado.update { it.copy(precios = nuevo) }
        }
    }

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
        // Un minuto, con 5 s de margen: el pulso de la pantalla es de 10 s y con 60 exactos la consulta se haría a los 70.
        val PULSO_DEL_PANORAMA: Duration = Duration.ofSeconds(55)
    }
}

package com.tecsup.grifo.movil.ui.asistente

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.AsistenteRepository
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.PanoramaRepository
import com.tecsup.grifo.movil.datos.Resultado
import com.tecsup.grifo.movil.datos.remoto.ContextoDto
import com.tecsup.grifo.movil.datos.remoto.TurnoAnterior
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

    // Los últimos turnos (pregunta + lo que el asistente eligió), para que entienda un «¿y ayer?». Solo en memoria.
    private var turnos: List<TurnoAnterior> = emptyList()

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
            val respuesta = when (val r = asistente.preguntar(pregunta, turnos)) {
                is Resultado.Exito -> {
                    r.dato.contexto?.takeIf { it.herramienta !in SIN_DATOS }?.let { recordar(pregunta, it) }
                    // Un saludo o un «eso no lo respondo» no traen cifras del sistema que verificar.
                    Mensaje(false, r.dato.respuesta, verificado = r.dato.herramienta !in SIN_DATOS,
                        bloques = r.dato.bloques.limpios(), resumen = r.dato.resumen?.takeIf { it.isNotBlank() })
                }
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

    private fun recordar(pregunta: String, c: ContextoDto) {
        val turno = TurnoAnterior(pregunta, c.herramienta, c.periodo, c.fecha, c.trabajador, c.elemento, c.comprobante, c.sede)
        turnos = (turnos + turno).takeLast(AsistenteRepository.TURNOS_DE_MEMORIA)
    }

    private companion object {
        // Las respuestas que no consultan nada: no se guardan como turno ni llevan la marca de cifras del sistema.
        val SIN_DATOS = setOf("conversacion", "fuera_de_alcance")
        const val MAXIMO = 500  // lo que acepta el servicio
        // Un minuto, con 5 s de margen: el pulso de la pantalla es de 10 s y con 60 exactos la consulta se haría a los 70.
        val PULSO_DEL_PANORAMA: Duration = Duration.ofSeconds(55)
    }
}

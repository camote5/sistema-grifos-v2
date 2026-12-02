package com.tecsup.grifo.movil.ui.asistente

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.AsistenteRepository
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.PanoramaRepository
import com.tecsup.grifo.movil.datos.Resultado
import com.tecsup.grifo.movil.datos.remoto.ContextoDto
import com.tecsup.grifo.movil.datos.remoto.TurnoGuardadoDto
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

    // Los turnos del historial que ya están en pantalla (un aviso llega por la revisión y también por el historial) y
    // el más viejo de ellos, para pedir la página anterior.
    private val pintados = mutableSetOf<Long>()
    private var masViejo: Long? = null

    // Después de todo el estado de arriba: la carga lo usa.
    init {
        cargarHistorial()
    }

    /** Un turno guardado sirve si trae respuesta y es una pregunta o un aviso (que no tiene pregunta). */
    private fun List<TurnoGuardadoDto?>?.utiles(): List<TurnoGuardadoDto> = orEmpty().filterNotNull()
        .filter { it.respuesta != null && (!it.pregunta.isNullOrBlank() || it.respuesta.aviso == true) }

    /** Los turnos como mensajes; cada uno se pinta una sola vez. Un aviso no lleva burbuja de pregunta. */
    private fun mensajesDe(guardados: List<TurnoGuardadoDto>): List<Mensaje> = guardados.flatMap { t ->
        if (t.id != null && !pintados.add(t.id)) return@flatMap emptyList()
        val respuesta = t.respuesta!!
        val esAviso = respuesta.aviso == true
        val delAsistente = Mensaje(false, respuesta.respuesta, verificado = respuesta.herramienta !in SIN_DATOS,
            bloques = respuesta.bloques.limpios(), resumen = respuesta.resumen?.takeIf { it.isNotBlank() }, aviso = esAviso,
            seguir = if (esAviso) Seguimiento.de(respuesta.contexto?.herramienta) else null, cuando = t.hora,
            destino = if (esAviso) Destino.de(respuesta.destino) else null, sugerencias = respuesta.sugerencias.limpias())
        if (esAviso) listOf(delAsistente) else listOf(Mensaje(true, t.pregunta.orEmpty()), delAsistente)
    }

    /** Lo que el asistente recuerda de un turno guardado; de un aviso, su título hace de pregunta. */
    private fun recordar(t: TurnoGuardadoDto) {
        val contexto = t.respuesta?.contexto?.takeIf { it.herramienta !in SIN_DATOS } ?: return
        val pregunta = t.pregunta?.takeIf { it.isNotBlank() }
            ?: t.respuesta.bloques.limpios().firstOrNull()?.titulo ?: return
        recordar(pregunta, contexto)
    }

    /**
     * Al abrir: lo ya conversado, que guarda el asistente en su máquina. Va delante de lo que se haya preguntado
     * mientras cargaba. Si no responde (o el asistente aún no lo tiene), el chat empieza en blanco, sin error.
     */
    private fun cargarHistorial() {
        viewModelScope.launch {
            when (val r = asistente.historial()) {
                is Resultado.Exito -> {
                    val guardados = r.dato.turnos.utiles()
                    if (guardados.isEmpty()) return@launch
                    val desde = guardados.indexOfLast { it.inicio == true }.coerceAtLeast(0)
                    // La memoria de seguimiento, si aún no se preguntó nada: solo el último hilo y solo consultas con datos.
                    if (turnos.isEmpty()) guardados.drop(desde).forEach(::recordar)
                    masViejo = guardados.first().id
                    val mensajes = mensajesDe(guardados)
                    _estado.update { it.copy(mensajes = mensajes + it.mensajes, hayMas = r.dato.hayMas == true) }
                }
                is Resultado.Fallo -> if (r.error == ErrorCarga.SESION_VENCIDA) _estado.update { it.copy(sesionVencida = true) }
            }
        }
    }

    /** Trae la página anterior del historial y la pone delante. Si falla, el botón sigue ahí para reintentar. */
    fun verAnteriores() {
        val antes = masViejo ?: return
        if (_estado.value.cargandoAnteriores) return
        _estado.update { it.copy(cargandoAnteriores = true) }
        viewModelScope.launch {
            when (val r = asistente.historial(antes)) {
                is Resultado.Exito -> {
                    val guardados = r.dato.turnos.utiles()
                    guardados.firstOrNull()?.id?.let { masViejo = it }
                    val mensajes = mensajesDe(guardados)
                    _estado.update { it.copy(mensajes = mensajes + it.mensajes, hayMas = r.dato.hayMas == true, cargandoAnteriores = false) }
                }
                is Resultado.Fallo -> _estado.update {
                    it.copy(cargandoAnteriores = false, sesionVencida = it.sesionVencida || r.error == ErrorCarga.SESION_VENCIDA)
                }
            }
        }
    }

    /** Los avisos que llegaron con la revisión mientras la app está abierta: van al final, una sola vez. */
    fun recibirAvisos(nuevos: List<TurnoGuardadoDto>) {
        val utiles = nuevos.utiles().filter { it.id == null || it.id !in pintados }
        if (utiles.isEmpty()) return
        utiles.forEach(::recordar)
        val mensajes = mensajesDe(utiles)
        _estado.update { it.copy(mensajes = it.mensajes + mensajes) }
    }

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
                        bloques = r.dato.bloques.limpios(), resumen = r.dato.resumen?.takeIf { it.isNotBlank() },
                        sugerencias = r.dato.sugerencias.limpias())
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

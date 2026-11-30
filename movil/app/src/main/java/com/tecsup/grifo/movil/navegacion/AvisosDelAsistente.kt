package com.tecsup.grifo.movil.navegacion

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.AsistenteRepository
import com.tecsup.grifo.movil.datos.Resultado
import com.tecsup.grifo.movil.datos.remoto.TurnoGuardadoDto
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Los avisos que el asistente escribe por iniciativa propia (docs/v2/backend.md 4.28). El asistente no tiene un proceso
 * que corra solo: revisa cuando la app se lo pide con la sesión del dueño. Vive en el grafo de las secciones: la barra
 * le pide revisar mientras se ve (como mucho cada 10 minutos) y muestra cuántos hay sin leer; el chat pinta los nuevos.
 * Si el asistente no responde no se reintenta antes ni se muestra error. Las novedades de las sedes llegan igual, por su
 * propia revisión (la burbuja la pide cada 20 s; aquí se limita a una cada 15 s); de lo no leído que no es propio salen el gesto de PetroIA, el globito y el «+N».
 */
class AvisosDelAsistente(
    private val asistente: AsistenteRepository,
    private val ahora: () -> Instant = Instant::now,
) : ViewModel() {

    private val _sinLeer = MutableStateFlow(0)
    val sinLeer: StateFlow<Int> = _sinLeer.asStateFlow()

    /** Los avisos llegados en esta sesión de la app, para que el chat abierto los pinte sin recargar. */
    private val _nuevos = MutableStateFlow<List<TurnoGuardadoDto>>(emptyList())
    val nuevos: StateFlow<List<TurnoGuardadoDto>> = _nuevos.asStateFlow()

    /** El gesto de lo más grave sin leer que llegó en esta sesión (sin lo propio); tranquilo si no hay nada. */
    private val _gesto = MutableStateFlow(Gesto.TRANQUILO)
    val gesto: StateFlow<Gesto> = _gesto.asStateFlow()

    /** Lo más grave de lo recién llegado que no es propio (entre iguales, lo más reciente), hasta que se guarda o se lee. */
    private val _globito = MutableStateFlow<TurnoGuardadoDto?>(null)
    val globito: StateFlow<TurnoGuardadoDto?> = _globito.asStateFlow()

    /** Cuántos de los llegados en esta sesión, sin los propios, siguen sin leer. */
    private val _nuevosSinLeer = MutableStateFlow(0)
    val nuevosSinLeer: StateFlow<Int> = _nuevosSinLeer.asStateFlow()

    private var revision: Job? = null
    private var ultimoIntento: Instant? = null
    private var revisionDeNovedades: Job? = null
    private var ultimaNovedad: Instant? = null
    private var lecturaDelHistorial: Job? = null

    // Los turnos ya recibidos (por cualquier camino: se cuentan y se pasan al chat una sola vez) y los gestos sin leer.
    private val recibidos = mutableSetOf<Long>()
    private val noLeidos = mutableListOf<Gesto>()
    // El sinLeer que ya se buscó en el historial: una brecha que no se cierra no se vuelve a buscar en cada revisión.
    private var sinLeerBuscado = 0
    // Cuántas veces se leyó el chat: lo que el historial trae después de una lectura ya está leído.
    private var lecturas = 0

    fun revisar() {
        val intento = ultimoIntento
        if (revision?.isActive == true) return
        if (intento != null && Duration.between(intento, ahora()) < PULSO) return
        ultimoIntento = ahora()
        revision = viewModelScope.launch {
            val r = asistente.revisarAvisos()
            if (r is Resultado.Exito) {
                _sinLeer.value = r.dato.sinLeer ?: 0
                recibir(r.dato.nuevos.orEmpty().filterNotNull(), delServidor = r.dato.sinLeer)
            }
        }
    }

    /** Se puede llamar seguido: pide como mucho una revisión cada 15 s (margen sobre la vuelta de 20 s) y nunca con otra en curso. */
    fun revisarNovedades() {
        val intento = ultimaNovedad
        if (revisionDeNovedades?.isActive == true) return
        if (intento != null && Duration.between(intento, ahora()) < CADA_NOVEDAD) return
        ultimaNovedad = ahora()
        revisionDeNovedades = viewModelScope.launch {
            val r = asistente.revisarNovedades()
            if (r is Resultado.Exito) {
                r.dato.sinLeer?.let { _sinLeer.value = it }
                recibir(r.dato.nuevos.orEmpty().filterNotNull(), delServidor = r.dato.sinLeer)
            }
        }
    }

    /**
     * Lo nuevo de una revisión, una sola vez por turno. El servidor entrega los nuevos a la primera revisión que pregunta:
     * si otro dispositivo (o el panel) se los llevó, llega solo un sinLeer mayor y lo que falta se lee del historial.
     * delServidor: el sinLeer que acaba de dar el servidor, si lo dio; manda sobre lo que se cuenta aquí.
     */
    private fun recibir(llegados: List<TurnoGuardadoDto>, yaLeidos: Boolean = false, delServidor: Int? = null) {
        val utiles = llegados.filter { it.respuesta != null && (it.id == null || recibidos.add(it.id)) }
        if (utiles.isNotEmpty()) {
            _nuevos.update { it + utiles }
            val ajenos = utiles.filter { it.respuesta?.propio != true }
            if (ajenos.isNotEmpty() && !yaLeidos) {
                noLeidos += ajenos.map(::gestoDe)
                _nuevosSinLeer.value = noLeidos.size
                _gesto.value = noLeidos.maxBy { it.gravedad }
                _globito.value = ajenos.reduce { elegido, t -> if (gestoDe(t).gravedad >= gestoDe(elegido).gravedad) t else elegido }
            }
        }
        if (delServidor != null) creerAlServidor(delServidor)
        if (utiles.isEmpty() && llegados.isEmpty()) buscarEnElHistorial()
    }

    /**
     * Si el servidor dice que hay menos sin leer de los que se cuentan aquí, otro equipo (el panel u otro celular) leyó
     * los más viejos: se le cree, para que la brecha con el historial se calcule bien. Con 0 todo quedó leído.
     */
    private fun creerAlServidor(sinLeer: Int) {
        if (sinLeer < sinLeerBuscado) sinLeerBuscado = sinLeer
        if (noLeidos.size <= sinLeer) return
        repeat(noLeidos.size - sinLeer) { noLeidos.removeAt(0) }
        _nuevosSinLeer.value = noLeidos.size
        if (noLeidos.isEmpty()) {
            _gesto.value = Gesto.TRANQUILO
            _globito.value = null
        } else {
            _gesto.value = noLeidos.maxBy { it.gravedad }
        }
    }

    private fun buscarEnElHistorial() {
        val faltan = _sinLeer.value - noLeidos.size
        if (faltan <= 0 || _sinLeer.value <= sinLeerBuscado || lecturaDelHistorial?.isActive == true) return
        sinLeerBuscado = _sinLeer.value
        val lecturasAlEmpezar = lecturas
        lecturaDelHistorial = viewModelScope.launch {
            val r = asistente.historial()
            if (r !is Resultado.Exito) return@launch
            // Solo lo que el asistente escribió solo y no es propio: lo más reciente, tantos como falten.
            val sinLeer = r.dato.turnos.orEmpty().filterNotNull().filter {
                it.respuesta?.aviso == true && it.pregunta.isNullOrBlank() && it.respuesta.propio != true && it.id !in recibidos
            }.takeLast(faltan)
            // Si el chat se leyó mientras tanto, van a la conversación sin volver a marcarse como no leídos.
            if (sinLeer.isNotEmpty()) recibir(sinLeer, yaLeidos = lecturas != lecturasAlEmpezar)
        }
    }

    /** La burbuja guardó el globito: el gesto y el contador siguen hasta que se lea. */
    fun guardarGlobito() {
        _globito.value = null
    }

    /** Con el chat abierto todo queda leído: el contador baja ya y se le dice al asistente. */
    fun leidos() {
        noLeidos.clear()
        _nuevosSinLeer.value = 0
        _gesto.value = Gesto.TRANQUILO
        _globito.value = null
        sinLeerBuscado = 0
        lecturas++
        if (_sinLeer.value == 0) return
        _sinLeer.value = 0
        viewModelScope.launch { asistente.marcarAvisosLeidos() }
    }

    private companion object {
        // Diez minutos, con 5 s de margen sobre el pulso de 10 s de la pantalla.
        val PULSO: Duration = Duration.ofSeconds(595)
        // 15 s: margen sobre la vuelta de 20 s de la burbuja, para que un reloj que atrasa no salte una vuelta ni se
        // descarte el pedido al volver de segundo plano.
        val CADA_NOVEDAD: Duration = Duration.ofSeconds(15)

        /** Un mensaje guardado sin gesto (o con uno que esta versión no conoce) se lee como tranquilo. */
        fun gestoDe(t: TurnoGuardadoDto): Gesto = when (t.respuesta?.gesto) {
            "alerta" -> Gesto.ALERTA
            "contento" -> Gesto.CONTENTO
            else -> Gesto.TRANQUILO
        }
    }
}

/** El gesto de PetroIA. PENSANDO lo pone la pantalla mientras espera una respuesta; aquí no se produce. */
enum class Gesto(internal val gravedad: Int) { TRANQUILO(0), ALERTA(2), CONTENTO(1), PENSANDO(-1) }

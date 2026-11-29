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
 * Si el asistente no responde no se reintenta antes ni se muestra error.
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

    private var revision: Job? = null
    private var ultimoIntento: Instant? = null

    fun revisar() {
        val intento = ultimoIntento
        if (revision?.isActive == true) return
        if (intento != null && Duration.between(intento, ahora()) < PULSO) return
        ultimoIntento = ahora()
        revision = viewModelScope.launch {
            val r = asistente.revisarAvisos()
            if (r is Resultado.Exito) {
                _sinLeer.value = r.dato.sinLeer ?: 0
                val llegados = r.dato.nuevos.orEmpty().filterNotNull()
                if (llegados.isNotEmpty()) _nuevos.update { it + llegados }
            }
        }
    }

    /** Con el chat abierto todo queda leído: el contador baja ya y se le dice al asistente. */
    fun leidos() {
        if (_sinLeer.value == 0) return
        _sinLeer.value = 0
        viewModelScope.launch { asistente.marcarAvisosLeidos() }
    }

    private companion object {
        // Diez minutos, con 5 s de margen sobre el pulso de 10 s de la pantalla.
        val PULSO: Duration = Duration.ofSeconds(595)
    }
}

package com.tecsup.grifo.movil.ui.estacion

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.MonitoreoRepository
import com.tecsup.grifo.movil.datos.Resultado
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Monitor de una estación: niveles de combustible, islas con sus despachadores y ventas en vivo, que se
 * actualizan solos cada 10 segundos. Solo consulta: el bloqueo está en Emergencia y el precio, en Precios.
 */
class EstacionViewModel(
    private val monitoreo: MonitoreoRepository,
    private val estacionId: Int,
    private val intervaloMillis: Long = 10_000,
) : ViewModel() {

    private val _estado = MutableStateFlow(EstacionUiState())
    val estado: StateFlow<EstacionUiState> = _estado.asStateFlow()

    init {
        viewModelScope.launch {
            while (true) {
                cargar()
                if (_estado.value.error == ErrorCarga.SESION_VENCIDA) break
                delay(intervaloMillis)
            }
        }
    }

    /** "Reintentar" tras un error. */
    fun reintentar() {
        viewModelScope.launch { cargar() }
    }

    private suspend fun cargar() {
        when (val resultado = monitoreo.estacion(estacionId)) {
            is Resultado.Exito -> _estado.update { it.copy(cargando = false, datos = resultado.dato, error = null) }
            is Resultado.Fallo -> _estado.update { it.copy(cargando = false, error = resultado.error) }
        }
    }
}

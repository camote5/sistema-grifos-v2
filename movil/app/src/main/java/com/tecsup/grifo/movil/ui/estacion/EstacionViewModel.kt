package com.tecsup.grifo.movil.ui.estacion

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.MonitoreoRepository
import com.tecsup.grifo.movil.datos.Resultado
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Monitor de una estación: niveles de combustible, islas con sus despachadores y ventas en vivo. La pantalla pide
 * refrescar al entrar y cada 10 segundos mientras se ve (ActualizarCada10Segundos); aquí no hay bucle propio, así que
 * en segundo plano no consulta. Solo consulta: el bloqueo está en Emergencia y el precio, en Precios.
 */
class EstacionViewModel(
    private val monitoreo: MonitoreoRepository,
    private val estacionId: Int,
) : ViewModel() {

    private val _estado = MutableStateFlow(EstacionUiState())
    val estado: StateFlow<EstacionUiState> = _estado.asStateFlow()

    private var enCurso: Job? = null

    init {
        refrescar()
    }

    /** Pide la estación; si ya hay una consulta en curso no pide otra. También es el «Reintentar». */
    fun refrescar() {
        if (enCurso?.isActive == true) return
        enCurso = viewModelScope.launch { cargar() }
    }

    private suspend fun cargar() {
        when (val resultado = monitoreo.estacion(estacionId)) {
            is Resultado.Exito -> _estado.update { it.copy(cargando = false, datos = resultado.dato, error = null) }
            is Resultado.Fallo -> _estado.update { it.copy(cargando = false, error = resultado.error) }
        }
    }
}

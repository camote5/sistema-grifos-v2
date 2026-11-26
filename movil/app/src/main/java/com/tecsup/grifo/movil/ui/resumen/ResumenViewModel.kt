package com.tecsup.grifo.movil.ui.resumen

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.AuthRepository
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.MonitoreoRepository
import com.tecsup.grifo.movil.datos.Resultado
import com.tecsup.grifo.movil.datos.remoto.dto.ResumenEjecutivoDto
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** error queda en null cuando la última consulta salió bien; si falla, se conserva el último resumen. */
data class ResumenUiState(
    val cargando: Boolean = true,
    val resumen: ResumenEjecutivoDto? = null,
    val error: ErrorCarga? = null,
    val sesionVencida: Boolean = false,
    val nombre: String = "",
    val rol: String = "",
)

/**
 * Resumen ejecutivo de todas las estaciones (prototipo "Resumen ejecutivo"). Lo comparten las
 * pestañas Resumen, Estaciones, Tanques y Auditoría, y se actualiza solo cada 10 segundos.
 */
class ResumenViewModel(
    private val monitoreo: MonitoreoRepository,
    private val auth: AuthRepository,
    private val intervaloMillis: Long = 10_000,
) : ViewModel() {

    private val _estado = MutableStateFlow(ResumenUiState())
    val estado: StateFlow<ResumenUiState> = _estado.asStateFlow()

    init {
        viewModelScope.launch {
            val sesion = auth.sesionVigente()
            _estado.update { it.copy(nombre = sesion?.nombre.orEmpty(), rol = sesion?.rol.orEmpty()) }
        }
        viewModelScope.launch {
            while (true) {
                cargar()
                if (_estado.value.sesionVencida) break
                delay(intervaloMillis)
            }
        }
    }

    fun refrescar() {
        viewModelScope.launch { cargar() }
    }

    private suspend fun cargar() {
        when (val resultado = monitoreo.resumen()) {
            is Resultado.Exito -> _estado.update { it.copy(cargando = false, resumen = resultado.dato, error = null) }
            is Resultado.Fallo -> _estado.update {
                it.copy(cargando = false, error = resultado.error,
                    sesionVencida = resultado.error == ErrorCarga.SESION_VENCIDA)
            }
        }
    }
}

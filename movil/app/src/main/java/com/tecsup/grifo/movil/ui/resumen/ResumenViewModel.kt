package com.tecsup.grifo.movil.ui.resumen

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.AuthRepository
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.ResumenCompartido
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
 * Provisional (se retira en la Tarea 6): da a Estaciones y Auditoría el resumen compartido del panel, que se
 * actualiza solo cada 10 segundos.
 */
class ResumenViewModel(
    private val compartido: ResumenCompartido,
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
            compartido.estado.collect { r ->
                _estado.update { it.copy(cargando = r.cargando, resumen = r.resumen, error = r.error,
                    sesionVencida = r.error == ErrorCarga.SESION_VENCIDA) }
            }
        }
        viewModelScope.launch {
            while (true) {
                compartido.refrescar()
                if (_estado.value.sesionVencida) break
                delay(intervaloMillis)
            }
        }
    }

    fun refrescar() {
        viewModelScope.launch { compartido.refrescar(forzar = true) }
    }
}

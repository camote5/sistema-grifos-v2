package com.tecsup.grifo.movil.ui.turno

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.PuestoRepository
import com.tecsup.grifo.movil.datos.PuestoTrabajo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class TurnoUiState(val cargando: Boolean = true, val puesto: PuestoTrabajo? = null)

/** Sección Turno: muestra el puesto elegido (GRIFO-36). */
class TurnoViewModel(private val repositorio: PuestoRepository) : ViewModel() {

    private val _estado = MutableStateFlow(TurnoUiState())
    val estado: StateFlow<TurnoUiState> = _estado.asStateFlow()

    init {
        recargar()
    }

    /** Se llama al volver de la selección, para mostrar el puesto recién elegido. */
    fun recargar() {
        viewModelScope.launch { _estado.value = TurnoUiState(cargando = false, puesto = repositorio.puestoActual()) }
    }
}

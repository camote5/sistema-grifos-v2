package com.tecsup.grifo.movil.ui.estaciones

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.ResumenCompartido
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Todas las estaciones, desde el resumen compartido del panel. Se abre desde Inicio. */
class EstacionesViewModel(private val resumen: ResumenCompartido) : ViewModel() {

    private val _estado = MutableStateFlow(EstacionesUiState())
    val estado: StateFlow<EstacionesUiState> = _estado.asStateFlow()

    init {
        viewModelScope.launch {
            resumen.estado.collect { r -> _estado.update { it.copy(cargando = r.cargando, resumen = r.resumen, error = r.error) } }
        }
        refrescar()
    }

    fun refrescar() {
        viewModelScope.launch { resumen.refrescar() }
    }

    fun actualizar() {
        viewModelScope.launch {
            _estado.update { it.copy(actualizando = true) }
            resumen.refrescar(forzar = true)
            _estado.update { it.copy(actualizando = false) }
        }
    }
}

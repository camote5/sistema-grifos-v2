package com.tecsup.grifo.movil.ui.auditoria

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.ResumenCompartido
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Auditoría: las últimas ventas de todas las estaciones, desde el resumen compartido. Se abre desde el menú de perfil. */
class AuditoriaViewModel(private val resumen: ResumenCompartido) : ViewModel() {

    private val _estado = MutableStateFlow(AuditoriaUiState())
    val estado: StateFlow<AuditoriaUiState> = _estado.asStateFlow()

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

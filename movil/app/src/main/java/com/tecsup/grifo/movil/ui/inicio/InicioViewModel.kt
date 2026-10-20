package com.tecsup.grifo.movil.ui.inicio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.AuthRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class InicioUiState(val username: String = "", val sesionCerrada: Boolean = false)

class InicioViewModel(private val repositorio: AuthRepository) : ViewModel() {

    private val _estado = MutableStateFlow(InicioUiState())
    val estado: StateFlow<InicioUiState> = _estado.asStateFlow()

    init {
        viewModelScope.launch {
            val sesion = repositorio.sesionVigente()
            _estado.update { it.copy(username = sesion?.username.orEmpty(), sesionCerrada = sesion == null) }
        }
    }

    fun cerrarSesion() {
        viewModelScope.launch {
            repositorio.cerrarSesion()
            _estado.update { it.copy(sesionCerrada = true) }
        }
    }
}

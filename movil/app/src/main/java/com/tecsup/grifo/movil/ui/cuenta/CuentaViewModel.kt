package com.tecsup.grifo.movil.ui.cuenta

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.AuthRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CuentaUiState(
    val username: String = "",
    val nombre: String = "",
    val rol: String = "",
    val sesionCerrada: Boolean = false,
)

/** Pestaña Ajustes: quién inició sesión y el cierre de sesión. */
class CuentaViewModel(private val repositorio: AuthRepository) : ViewModel() {

    private val _estado = MutableStateFlow(CuentaUiState())
    val estado: StateFlow<CuentaUiState> = _estado.asStateFlow()

    init {
        viewModelScope.launch {
            val sesion = repositorio.sesionVigente()
            _estado.update {
                it.copy(username = sesion?.username.orEmpty(), nombre = sesion?.nombre.orEmpty(),
                    rol = sesion?.rol.orEmpty(), sesionCerrada = sesion == null)
            }
        }
    }

    fun cerrarSesion() {
        viewModelScope.launch {
            repositorio.cerrarSesion()
            _estado.update { it.copy(sesionCerrada = true) }
        }
    }
}

package com.tecsup.grifo.movil.ui.acceso

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.AuthRepository
import com.tecsup.grifo.movil.datos.ResultadoAcceso
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Pantalla de inicio de sesión del playero (GRIFO-21). */
class LoginViewModel(private val repositorio: AuthRepository) : ViewModel() {

    private val _estado = MutableStateFlow(LoginUiState())
    val estado: StateFlow<LoginUiState> = _estado.asStateFlow()

    fun cambiarUsuario(valor: String) = _estado.update { it.copy(username = valor, error = null, faltanDatos = false) }

    fun cambiarContrasena(valor: String) = _estado.update { it.copy(password = valor, error = null, faltanDatos = false) }

    fun iniciarSesion() {
        val actual = _estado.value
        if (actual.cargando) return
        if (actual.username.isBlank() || actual.password.isBlank()) {
            _estado.update { it.copy(faltanDatos = true) }
            return
        }
        _estado.update { it.copy(cargando = true, error = null) }
        viewModelScope.launch {
            when (val resultado = repositorio.iniciarSesion(actual.username, actual.password)) {
                is ResultadoAcceso.Exito -> _estado.update { it.copy(cargando = false, sesionIniciada = true) }
                is ResultadoAcceso.Fallo -> _estado.update { it.copy(cargando = false, error = resultado.error, password = "") }
            }
        }
    }
}

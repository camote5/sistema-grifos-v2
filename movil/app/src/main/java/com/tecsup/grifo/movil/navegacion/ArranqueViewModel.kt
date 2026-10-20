package com.tecsup.grifo.movil.navegacion

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.AuthRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Decide la primera pantalla: con una sesión vigente guardada, el playero entra directo (GRIFO-21). */
class ArranqueViewModel(repositorio: AuthRepository) : ViewModel() {

    /** null mientras se lee la sesión guardada; luego RutaInicio o RutaLogin. */
    private val _destino = MutableStateFlow<Any?>(null)
    val destino: StateFlow<Any?> = _destino.asStateFlow()

    init {
        viewModelScope.launch {
            _destino.value = if (repositorio.sesionVigente() != null) RutaInicio else RutaLogin
        }
    }
}

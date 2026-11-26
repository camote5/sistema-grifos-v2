package com.tecsup.grifo.movil.navegacion

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.AuthRepository
import com.tecsup.grifo.movil.datos.ControlDeSesion
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Decide la primera pantalla: con una sesión vigente guardada, el dueño entra directo. */
class ArranqueViewModel(repositorio: AuthRepository, control: ControlDeSesion) : ViewModel() {

    /** Un aviso cada vez que la sesión venció y hay que volver al ingreso. */
    val sesionVencida: Flow<Unit> = control.vencida

    /** null mientras se lee la sesión guardada; luego RutaPanel o RutaLogin. */
    private val _destino = MutableStateFlow<Any?>(null)
    val destino: StateFlow<Any?> = _destino.asStateFlow()

    init {
        viewModelScope.launch {
            _destino.value = if (repositorio.sesionVigente() != null) RutaPanel else RutaLogin
        }
    }
}

package com.tecsup.grifo.movil.ui.seleccion

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.IslaDisponible
import com.tecsup.grifo.movil.datos.PuestoRepository
import com.tecsup.grifo.movil.datos.Resultado
import com.tecsup.grifo.movil.datos.SurtidorDisponible
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SeleccionIslaUiState(
    val cargando: Boolean = true,
    val islas: List<IslaDisponible> = emptyList(),
    val error: ErrorCarga? = null,
    val surtidorElegidoId: Int? = null,
    val eleccionGuardada: Boolean = false,
)

/** El playero elige dónde trabaja antes de registrar despachos (GRIFO-36). */
class SeleccionIslaViewModel(private val repositorio: PuestoRepository) : ViewModel() {

    private val _estado = MutableStateFlow(SeleccionIslaUiState())
    val estado: StateFlow<SeleccionIslaUiState> = _estado.asStateFlow()

    init {
        cargar()
    }

    fun cargar() {
        _estado.update { it.copy(cargando = true, error = null) }
        viewModelScope.launch {
            val actual = repositorio.puestoActual()?.surtidorId
            when (val resultado = repositorio.islasDisponibles()) {
                is Resultado.Exito -> _estado.update {
                    it.copy(cargando = false, islas = resultado.datos, surtidorElegidoId = actual)
                }
                is Resultado.Fallo -> _estado.update { it.copy(cargando = false, error = resultado.error) }
            }
        }
    }

    fun elegir(isla: IslaDisponible, surtidor: SurtidorDisponible) {
        viewModelScope.launch {
            repositorio.elegir(isla, surtidor)
            _estado.update { it.copy(surtidorElegidoId = surtidor.id, eleccionGuardada = true) }
        }
    }
}

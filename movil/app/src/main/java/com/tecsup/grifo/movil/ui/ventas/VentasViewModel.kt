package com.tecsup.grifo.movil.ui.ventas

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.ResumenCompartido
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Ventas de hoy. Usa el resumen compartido del panel (la misma consulta que Inicio). La sede elegida se guarda
 * en el SavedStateHandle para sobrevivir al giro y al cierre del proceso. Los períodos llegan en la M2.
 */
class VentasViewModel(
    private val resumen: ResumenCompartido,
    private val guardado: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {

    private val _estado = MutableStateFlow(VentasUiState(sedeId = guardado.get<Int>(SEDE)))
    val estado: StateFlow<VentasUiState> = _estado.asStateFlow()

    init {
        viewModelScope.launch {
            resumen.estado.collect { r -> _estado.update { it.copy(cargando = r.cargando, resumen = r.resumen, error = r.error) } }
        }
        refrescar()
    }

    fun elegirSede(id: Int?) {
        guardado[SEDE] = id
        _estado.update { it.copy(sedeId = id) }
    }

    /** Al entrar y cada 10 s mientras se ve: no repite una consulta hecha hace pocos segundos. */
    fun refrescar() {
        viewModelScope.launch { resumen.refrescar() }
    }

    /** Deslizar para actualizar o Reintentar. */
    fun actualizar() {
        viewModelScope.launch {
            _estado.update { it.copy(actualizando = true) }
            resumen.refrescar(forzar = true)
            _estado.update { it.copy(actualizando = false) }
        }
    }

    private companion object {
        const val SEDE = "sede"
    }
}

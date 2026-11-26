package com.tecsup.grifo.movil.ui.emergencia

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.MonitoreoRepository
import com.tecsup.grifo.movil.datos.Resultado
import com.tecsup.grifo.movil.datos.ResumenCompartido
import com.tecsup.grifo.movil.ui.componentes.textoDeError
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Emergencia: el estado de cada sede y el bloqueo remoto. Bloquear exige un motivo (hasta 200 letras, lo que guarda
 * la API); desbloquear no. Mientras una petición está en curso no se acepta otra, así un doble toque envía una sola.
 */
class EmergenciaViewModel(
    private val resumen: ResumenCompartido,
    private val monitoreo: MonitoreoRepository,
) : ViewModel() {

    private val _estado = MutableStateFlow(EmergenciaUiState())
    val estado: StateFlow<EmergenciaUiState> = _estado.asStateFlow()

    init {
        viewModelScope.launch {
            resumen.estado.collect { r -> _estado.update { it.copy(cargando = r.cargando, resumen = r.resumen, error = r.error) } }
        }
        refrescar()
    }

    /** Al entrar y cada 10 s mientras se ve. */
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

    /** Abre el diálogo de la sede: bloquearla si está operando, desbloquearla si está bloqueada. */
    fun abrirDialogo(estacionId: Int) {
        val sede = _estado.value.sedes.firstOrNull { it.id == estacionId } ?: return
        _estado.update { it.copy(dialogo = DialogoBloqueo(sede.id, sede.codigo, sede.nombre, bloquear = !sede.bloqueada)) }
    }

    fun cerrarDialogo() = _estado.update { if (it.dialogo?.enviando == true) it else it.copy(dialogo = null) }

    fun mensajeMostrado() = _estado.update { it.copy(mensaje = null) }

    fun confirmar(motivo: String) {
        val dialogo = _estado.value.dialogo ?: return
        if (dialogo.enviando) return
        val limpio = motivo.trim()
        if (dialogo.bloquear && limpio.isEmpty()) {
            _estado.update { it.copy(dialogo = dialogo.copy(error = R.string.emergencia_motivo_obligatorio, mensajeApi = null)) }
            return
        }
        if (dialogo.bloquear && limpio.length > MAXIMO_MOTIVO) {
            _estado.update { it.copy(dialogo = dialogo.copy(error = R.string.emergencia_motivo_largo, mensajeApi = null)) }
            return
        }
        _estado.update { it.copy(dialogo = dialogo.copy(enviando = true, error = null, mensajeApi = null)) }
        viewModelScope.launch {
            when (val r = monitoreo.cambiarBloqueo(dialogo.estacionId, dialogo.bloquear, limpio.takeIf { dialogo.bloquear })) {
                is Resultado.Exito -> {
                    _estado.update {
                        it.copy(dialogo = null, mensaje = if (dialogo.bloquear) R.string.emergencia_bloqueada else R.string.emergencia_desbloqueada)
                    }
                    resumen.refrescar(forzar = true)
                }
                is Resultado.Fallo -> _estado.update {
                    it.copy(dialogo = dialogo.copy(
                        enviando = false,
                        mensajeApi = r.mensaje.takeIf { r.error == ErrorCarga.REGLA },
                        error = if (r.error == ErrorCarga.REGLA && r.mensaje != null) null else textoDeError(r.error),
                    ))
                }
            }
        }
    }

    private companion object {
        const val MAXIMO_MOTIVO = 200
    }
}

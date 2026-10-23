package com.tecsup.grifo.movil.ui.estacion

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.EstacionConPrecios
import com.tecsup.grifo.movil.datos.MonitoreoRepository
import com.tecsup.grifo.movil.datos.Resultado
import com.tecsup.grifo.movil.datos.remoto.ProductoDto
import com.tecsup.grifo.movil.ui.componentes.Formato
import java.math.BigDecimal
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** mensaje es un aviso de una sola vez (resultado de cambiar un precio o el bloqueo). */
data class EstacionUiState(
    val cargando: Boolean = true,
    val datos: EstacionConPrecios? = null,
    val error: ErrorCarga? = null,
    val mensaje: String? = null,
    val trabajando: Boolean = false,
    val sesionVencida: Boolean = false,
)

/**
 * Monitor y control remoto de una estación (prototipo "Monitor de estación"): niveles con su
 * precio, islas con sus despachadores, ventas en vivo, cambio de precio y bloqueo de emergencia.
 */
class EstacionViewModel(
    private val monitoreo: MonitoreoRepository,
    private val estacionId: Int,
    private val intervaloMillis: Long = 10_000,
) : ViewModel() {

    private val _estado = MutableStateFlow(EstacionUiState())
    val estado: StateFlow<EstacionUiState> = _estado.asStateFlow()

    init {
        viewModelScope.launch {
            while (true) {
                cargar()
                if (_estado.value.sesionVencida) break
                delay(intervaloMillis)
            }
        }
    }

    /** El precio se escribe con punto decimal y hasta 2 decimales, mayor que cero. */
    fun cambiarPrecio(producto: ProductoDto, texto: String) {
        val precio = texto.trim().replace(',', '.').toBigDecimalOrNull()
        if (precio == null || precio.signum() <= 0 || precio.scale() > 2 || precio > MAXIMO_PRECIO) {
            _estado.update { it.copy(mensaje = "Escribe un precio válido, por ejemplo 16.90.") }
            return
        }
        ejecutar("${producto.nombre}: nuevo precio S/ ${precio.setScale(2)} por ${Formato.nombreDeUnidad(producto.unidad)}.") {
            monitoreo.cambiarPrecio(producto.id, precio)
        }
    }

    /** Bloquear exige un motivo; desbloquear no. */
    fun cambiarBloqueo(bloquear: Boolean, motivo: String) {
        if (bloquear && motivo.isBlank()) {
            _estado.update { it.copy(mensaje = "Indica el motivo del bloqueo.") }
            return
        }
        ejecutar(if (bloquear) "Estación bloqueada: no se puede vender." else "Estación desbloqueada.") {
            monitoreo.cambiarBloqueo(estacionId, bloquear, motivo.trim().ifBlank { null })
        }
    }

    fun mensajeMostrado() {
        _estado.update { it.copy(mensaje = null) }
    }

    private fun ejecutar(exito: String, accion: suspend () -> Resultado<*>) {
        viewModelScope.launch {
            _estado.update { it.copy(trabajando = true) }
            when (val resultado = accion()) {
                is Resultado.Exito -> {
                    _estado.update { it.copy(trabajando = false, mensaje = exito) }
                    cargar()
                }
                is Resultado.Fallo -> _estado.update {
                    it.copy(trabajando = false, mensaje = resultado.mensaje ?: mensajeDe(resultado.error),
                        sesionVencida = resultado.error == ErrorCarga.SESION_VENCIDA)
                }
            }
        }
    }

    private suspend fun cargar() {
        when (val resultado = monitoreo.estacion(estacionId)) {
            is Resultado.Exito -> _estado.update { it.copy(cargando = false, datos = resultado.dato, error = null) }
            is Resultado.Fallo -> _estado.update {
                it.copy(cargando = false, error = resultado.error,
                    sesionVencida = resultado.error == ErrorCarga.SESION_VENCIDA)
            }
        }
    }

    companion object {
        val MAXIMO_PRECIO = BigDecimal("99999999.99")

        fun mensajeDe(error: ErrorCarga): String = when (error) {
            ErrorCarga.SIN_CONEXION -> "Sin conexión con el servidor. Intenta de nuevo."
            ErrorCarga.SESION_VENCIDA -> "Tu sesión venció."
            ErrorCarga.REGLA, ErrorCarga.DESCONOCIDO -> "No se pudo completar. Intenta de nuevo."
        }
    }
}

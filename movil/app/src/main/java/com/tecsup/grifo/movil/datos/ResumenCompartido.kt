package com.tecsup.grifo.movil.datos

import com.tecsup.grifo.movil.datos.remoto.dto.ResumenEjecutivoDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Lo último que se sabe del resumen. Si la última consulta falló (error != null) y hay resumen, son los datos
 * anteriores: la pantalla debe decir que están desactualizados.
 */
data class EstadoResumen(
    val cargando: Boolean = true,
    val resumen: ResumenEjecutivoDto? = null,
    val error: ErrorCarga? = null,
)

/**
 * Una sola consulta del resumen en memoria para Inicio, Ventas y el resto de pantallas del panel. Las pantallas
 * piden refrescarlo al entrar y cada 10 s mientras se ven; si ya se consultó hace poco (vigenciaMillis) no se
 * vuelve a pedir, salvo con forzar (deslizar para actualizar o Reintentar).
 */
class ResumenCompartido(
    private val monitoreo: MonitoreoRepository,
    private val reloj: () -> Long = System::currentTimeMillis,
    private val vigenciaMillis: Long = 5_000,
) {
    private val _estado = MutableStateFlow(EstadoResumen())
    val estado: StateFlow<EstadoResumen> = _estado.asStateFlow()

    private val candado = Mutex()
    private var ultimaCarga: Long? = null

    suspend fun refrescar(forzar: Boolean = false) = candado.withLock {
        val ultima = ultimaCarga
        if (!forzar && ultima != null && reloj() - ultima < vigenciaMillis) return@withLock
        when (val resultado = monitoreo.resumen()) {
            is Resultado.Exito -> {
                ultimaCarga = reloj()
                _estado.value = EstadoResumen(cargando = false, resumen = resultado.dato, error = null)
            }
            is Resultado.Fallo -> _estado.value = _estado.value.copy(cargando = false, error = resultado.error)
        }
    }
}

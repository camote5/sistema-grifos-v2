package com.tecsup.grifo.movil.ui.inicio

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.AuthRepository
import com.tecsup.grifo.movil.datos.PreciosRepository
import com.tecsup.grifo.movil.datos.Resultado
import com.tecsup.grifo.movil.datos.ResumenCompartido
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Inicio del dueño: indicadores de hoy por sede, avisos y precios de la sede. El resumen es el compartido del
 * panel; los precios se piden al entrar y al actualizar (cambian poco). La sede elegida se guarda en el
 * SavedStateHandle: sobrevive al giro de pantalla y a que Android cierre el proceso.
 */
class InicioViewModel(
    private val resumen: ResumenCompartido,
    private val precios: PreciosRepository,
    auth: AuthRepository,
    private val guardado: SavedStateHandle = SavedStateHandle(),
    private val ahora: () -> Instant = Instant::now,
) : ViewModel() {

    private val _estado = MutableStateFlow(InicioUiState(sedeId = guardado.get<Int>(SEDE)))
    val estado: StateFlow<InicioUiState> = _estado.asStateFlow()

    private var cargaDePrecios: Job? = null
    private var ultimoIntentoDePrecios: java.time.Instant? = null

    init {
        viewModelScope.launch {
            resumen.estado.collect { r -> _estado.update { it.copy(cargando = r.cargando, resumen = r.resumen, error = r.error) } }
        }
        viewModelScope.launch {
            _estado.update { it.copy(nombre = auth.sesionVigente()?.nombre.orEmpty()) }
        }
        viewModelScope.launch {
            resumen.refrescar()
            cargarPrecios()
        }
    }

    fun elegirSede(id: Int?) {
        guardado[SEDE] = id
        _estado.update { it.copy(sedeId = id) }
    }

    /**
     * Lo llama la pantalla al entrar y cada 10 s mientras se ve: no repite una consulta del resumen hecha hace pocos
     * segundos, y los precios (que cambian poco) se vuelven a pedir si tienen más de un minuto.
     */
    fun refrescar() {
        viewModelScope.launch {
            resumen.refrescar()
            // No se interrumpe una carga en curso (en una red lenta nunca terminaría) y, si la última falló, se
            // reintenta al minuto y no en cada refresco de 10 s.
            val intento = ultimoIntentoDePrecios
            val vencidos = intento == null || Duration.between(intento, ahora()) > VIGENCIA_DE_PRECIOS
            if (vencidos && cargaDePrecios?.isActive != true) cargarPrecios()
        }
    }

    /** Deslizar para actualizar o Reintentar: vuelve a pedir el resumen y los precios. */
    fun actualizar() {
        viewModelScope.launch {
            _estado.update { it.copy(actualizando = true) }
            resumen.refrescar(forzar = true)
            cargarPrecios().join()
            _estado.update { it.copy(actualizando = false) }
        }
    }

    /** Una sola carga de precios a la vez: pedir otra cancela la anterior. Si falla, se conservan los anteriores. */
    private fun cargarPrecios(): Job {
        cargaDePrecios?.cancel()
        ultimoIntentoDePrecios = ahora()
        val trabajo = viewModelScope.launch {
            _estado.update { it.copy(preciosCargando = true) }
            val combustibles = when (val r = precios.productos()) {
                is Resultado.Exito -> r.dato
                is Resultado.Fallo -> return@launch _estado.update { it.copy(preciosCargando = false, preciosError = r.error) }
            }
            val porSede = linkedMapOf<Int, MutableList<FilaDePrecio>>()
            for (combustible in combustibles) {
                when (val r = precios.preciosPorEstacion(combustible.id)) {
                    is Resultado.Exito -> r.dato.forEach { porSede.getOrPut(it.estacionId) { mutableListOf() } += FilaDePrecio(combustible.nombre, it.precio) }
                    is Resultado.Fallo -> return@launch _estado.update { it.copy(preciosCargando = false, preciosError = r.error) }
                }
            }
            _estado.update { it.copy(precios = porSede, preciosCargando = false, preciosError = null, preciosActualizadoEn = ahora()) }
        }
        cargaDePrecios = trabajo
        return trabajo
    }

    private companion object {
        const val SEDE = "sede"
        val VIGENCIA_DE_PRECIOS: Duration = Duration.ofSeconds(60)
    }
}

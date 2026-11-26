package com.tecsup.grifo.movil.ui.precios

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.PreciosRepository
import com.tecsup.grifo.movil.datos.Resultado
import com.tecsup.grifo.movil.ui.componentes.textoDeError
import java.math.BigDecimal
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Precios por sede, sus movimientos de 30 días y el cambio de precio. La sede y el combustible elegidos se guardan
 * en el SavedStateHandle. Con ms-precios activo la API responde 409 al cambiar un precio: se muestra su mensaje y
 * no se vuelve a ofrecer ni a enviar.
 */
class PreciosViewModel(
    private val precios: PreciosRepository,
    private val guardado: SavedStateHandle = SavedStateHandle(),
    private val ahora: () -> Instant = Instant::now,
) : ViewModel() {

    private val _estado = MutableStateFlow(PreciosUiState(sedeId = guardado.get<Int>(SEDE), productoGraficoId = guardado.get<Int>(PRODUCTO)))
    val estado: StateFlow<PreciosUiState> = _estado.asStateFlow()

    init {
        cargar()
    }

    fun reintentar() = cargar()

    fun elegirSede(id: Int) {
        guardado[SEDE] = id
        _estado.update { it.copy(sedeId = id) }
        cargarHistorial()
    }

    fun elegirProducto(id: Int) {
        guardado[PRODUCTO] = id
        _estado.update { it.copy(productoGraficoId = id) }
        cargarHistorial()
    }

    fun abrirDialogo(productoId: Int) {
        val estado = _estado.value
        if (estado.cambioBloqueado) return
        val producto = estado.productos.firstOrNull { it.id == productoId } ?: return
        val vigente = estado.vigentes.firstOrNull { it.productoId == productoId }
        _estado.update { it.copy(dialogo = DialogoDePrecio(productoId, producto.nombre, vigente?.precio)) }
    }

    fun cerrarDialogo() = _estado.update { it.copy(dialogo = null) }

    fun mensajeMostrado() = _estado.update { it.copy(mensaje = null) }

    /** El precio se escribe con coma o punto y hasta 2 decimales, mayor que cero; se envía con 2 decimales. */
    fun cambiarPrecio(texto: String) {
        val estado = _estado.value
        val dialogo = estado.dialogo ?: return
        if (dialogo.enviando || estado.cambioBloqueado) return
        val precio = texto.trim().replace(',', '.').toBigDecimalOrNull()
        if (precio == null || precio.signum() <= 0 || precio.scale() > 2 || precio > MAXIMO) {
            _estado.update { it.copy(dialogo = dialogo.copy(error = R.string.precios_invalido, mensajeApi = null)) }
            return
        }
        _estado.update { it.copy(dialogo = dialogo.copy(enviando = true, error = null, mensajeApi = null)) }
        viewModelScope.launch {
            when (val r = precios.cambiarPrecio(dialogo.productoId, precio.setScale(2))) {
                is Resultado.Exito -> {
                    _estado.update { it.copy(dialogo = null, mensaje = R.string.precios_cambiado) }
                    cargar(conPantallaDeCarga = false)
                }
                is Resultado.Fallo -> _estado.update {
                    val bloqueado = r.codigo == 409
                    it.copy(
                        cambioBloqueado = it.cambioBloqueado || bloqueado,
                        dialogo = dialogo.copy(
                            enviando = false,
                            mensajeApi = r.mensaje.takeIf { r.error == ErrorCarga.REGLA },
                            error = if (r.error == ErrorCarga.REGLA && r.mensaje != null) null else textoDeError(r.error),
                        ),
                    )
                }
            }
        }
    }

    private fun cargar(conPantallaDeCarga: Boolean = true) {
        viewModelScope.launch {
            if (conPantallaDeCarga) _estado.update { it.copy(cargando = true, error = null) }
            val productos = when (val r = precios.productos()) {
                is Resultado.Exito -> r.dato
                is Resultado.Fallo -> return@launch _estado.update { it.copy(cargando = false, error = r.error) }
            }
            val porEstacion = linkedMapOf<Int, List<com.tecsup.grifo.movil.datos.remoto.dto.PrecioPorEstacionDto>>()
            for (producto in productos) {
                when (val r = precios.preciosPorEstacion(producto.id)) {
                    is Resultado.Exito -> porEstacion[producto.id] = r.dato
                    is Resultado.Fallo -> return@launch _estado.update { it.copy(cargando = false, error = r.error) }
                }
            }
            _estado.update { it.copy(cargando = false, error = null, productos = productos, porEstacion = porEstacion) }
            cargarHistorial()
        }
    }

    private fun cargarHistorial() {
        val estado = _estado.value
        val producto = estado.productoDelGrafico ?: return
        val sede = estado.sedeActiva ?: return
        viewModelScope.launch {
            _estado.update { it.copy(historialCargando = true, historialError = null) }
            when (val r = precios.historial(producto.id, sede)) {
                is Resultado.Exito -> _estado.update {
                    // Una respuesta tardía de otra elección no pisa la actual.
                    if (it.productoDelGrafico?.id != producto.id || it.sedeActiva != sede) it
                    else it.copy(historialCargando = false, historial = r.dato, movimientos = movimientosDe(r.dato, ahora()))
                }
                is Resultado.Fallo -> _estado.update { it.copy(historialCargando = false, historialError = r.error) }
            }
        }
    }

    fun reintentarHistorial() = cargarHistorial()

    private companion object {
        const val SEDE = "sede"
        const val PRODUCTO = "producto"
        val MAXIMO = BigDecimal("99999999.99")
    }
}

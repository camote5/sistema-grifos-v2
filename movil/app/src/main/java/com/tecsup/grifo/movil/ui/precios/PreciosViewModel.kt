package com.tecsup.grifo.movil.ui.precios

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.PreciosRepository
import com.tecsup.grifo.movil.datos.Resultado
import com.tecsup.grifo.movil.ui.componentes.textoDeError
import com.tecsup.grifo.movil.datos.remoto.dto.PrecioPorEstacionDto
import com.tecsup.grifo.movil.ui.componentes.Formato
import java.time.Duration
import java.time.OffsetDateTime
import kotlinx.coroutines.Job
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

    private var carga: Job? = null
    private var cargaDeHistorial: Job? = null

    init {
        cargar(conPantallaDeCarga = true)
    }

    /** «Reintentar»: tras un error sin datos, la carga completa; con datos anteriores, una recarga. */
    fun reintentar() = if (_estado.value.productos.isEmpty()) cargar(conPantallaDeCarga = true) else actualizar()

    /** Deslizar para actualizar. */
    fun actualizar() {
        _estado.update { it.copy(actualizando = true) }
        cargar(conPantallaDeCarga = false)
    }

    /** Al volver a la pestaña: recarga si los precios tienen más de un minuto (o si nunca llegaron). */
    fun refrescarSiViejo() {
        val estado = _estado.value
        val cargados = estado.actualizadoEn
        when {
            estado.cargando || estado.actualizando -> Unit
            cargados == null -> cargar(conPantallaDeCarga = true)
            Duration.between(cargados, ahora()) > VIGENCIA -> cargar(conPantallaDeCarga = false)
        }
    }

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

    /** El precio son dígitos con coma o punto y hasta 2 decimales (sin signo ni exponente), mayor que cero; se envía con 2 decimales. */
    fun cambiarPrecio(texto: String) {
        val estado = _estado.value
        val dialogo = estado.dialogo ?: return
        if (dialogo.enviando || estado.cambioBloqueado) return
        val limpio = texto.trim()
        val precio = if (FORMATO_DE_PRECIO.matches(limpio)) limpio.replace(',', '.').toBigDecimalOrNull() else null
        if (precio == null || precio.signum() <= 0) {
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
                    // Solo el 409 de «los precios los publica ms-precios» cierra el cambio a mano; otro 409 admite reintento.
                    val publicaMs = r.codigo == 409 && r.mensaje?.contains("ms-precios", ignoreCase = true) == true
                    it.copy(
                        cambioBloqueado = it.cambioBloqueado || publicaMs,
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

    /** Una sola carga a la vez: pedir otra cancela la anterior. Si falla con datos previos, se conservan y se marcan. */
    private fun cargar(conPantallaDeCarga: Boolean) {
        carga?.cancel()
        carga = viewModelScope.launch {
            if (conPantallaDeCarga) _estado.update { it.copy(cargando = true, error = null) }
            fun falla(error: ErrorCarga) = _estado.update {
                if (it.productos.isEmpty()) it.copy(cargando = false, actualizando = false, error = error)
                else it.copy(cargando = false, actualizando = false, errorDeActualizacion = error)
            }
            val productos = when (val r = precios.productos()) {
                is Resultado.Exito -> r.dato
                is Resultado.Fallo -> return@launch falla(r.error)
            }
            val porEstacion = linkedMapOf<Int, List<PrecioPorEstacionDto>>()
            for (producto in productos) {
                when (val r = precios.preciosPorEstacion(producto.id)) {
                    is Resultado.Exito -> porEstacion[producto.id] = r.dato
                    is Resultado.Fallo -> return@launch falla(r.error)
                }
            }
            _estado.update {
                it.copy(cargando = false, actualizando = false, error = null, errorDeActualizacion = null,
                    productos = productos, porEstacion = porEstacion, actualizadoEn = ahora())
            }
            cargarHistorial()
        }
    }

    /**
     * El historial de la elección actual. Una sede con precio propio muestra el suyo (con el precio de la empresa que
     * regía antes, si la API lo da); una que cobra el precio de la empresa muestra el de la empresa.
     */
    private fun cargarHistorial() {
        val estado = _estado.value
        val producto = estado.productoDelGrafico ?: return
        val sede = estado.sedeActiva ?: return
        val deEmpresa = estado.porEstacion[producto.id]?.firstOrNull { it.estacionId == sede }?.origen != "ESTACION"
        cargaDeHistorial?.cancel()
        cargaDeHistorial = viewModelScope.launch {
            _estado.update {
                it.copy(historialCargando = true, historialError = null, movimientos = null, historialDeEmpresa = deEmpresa, precioPropioDesde = null)
            }
            val propio = if (deEmpresa) null else when (val r = precios.historial(producto.id, sede)) {
                is Resultado.Exito -> r.dato
                is Resultado.Fallo -> return@launch fallaHistorial(producto.id, sede, r.error)
            }
            val empresa = when (val r = precios.historial(producto.id, null)) {
                is Resultado.Exito -> r.dato
                is Resultado.Fallo -> if (deEmpresa) return@launch fallaHistorial(producto.id, sede, r.error) else emptyList()
            }
            val lista = if (propio == null) empresa else conPrecioAnterior(propio, empresa)
            val movimientos = movimientosDe(lista, ahora())
            val primerPropio = propio?.minOfOrNull { OffsetDateTime.parse(it.vigenteDesde) }
            val propioDesde = primerPropio?.takeIf { lista.size == propio.size && movimientos.sinCambios && it.isAfter(movimientos.desde) }
                ?.let { Formato.diaMes(it.toString()) }
            _estado.update {
                // Una respuesta tardía de otra elección no pisa la actual.
                if (it.productoDelGrafico?.id != producto.id || it.sedeActiva != sede) it
                else it.copy(historialCargando = false, historial = lista, movimientos = movimientos, precioPropioDesde = propioDesde)
            }
        }
    }

    private fun fallaHistorial(productoId: Int, sede: Int, error: ErrorCarga) = _estado.update {
        if (it.productoDelGrafico?.id != productoId || it.sedeActiva != sede) it
        else it.copy(historialCargando = false, historialError = error)
    }

    fun reintentarHistorial() = cargarHistorial()

    private companion object {
        const val SEDE = "sede"
        const val PRODUCTO = "producto"
        val VIGENCIA: Duration = Duration.ofSeconds(60)
        val FORMATO_DE_PRECIO = Regex("""\d{1,8}([.,]\d{1,2})?""")
    }
}

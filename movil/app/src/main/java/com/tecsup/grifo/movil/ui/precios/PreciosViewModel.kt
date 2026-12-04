package com.tecsup.grifo.movil.ui.precios

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.PanoramaRepository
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
 * en el SavedStateHandle. El cambio lo fija el dueño en ms-precios, por sede y con motivo; si el precio se aleja del
 * actual, primero pide confirmar el salto o escribirlo dos veces (docs/v2/movil.md).
 */
class PreciosViewModel(
    private val precios: PreciosRepository,
    private val guardado: SavedStateHandle = SavedStateHandle(),
    /** Las señales del mercado («Mercado hoy»); sin él no hay tarjeta. */
    private val panorama: PanoramaRepository? = null,
    private val ahora: () -> Instant = Instant::now,
) : ViewModel() {

    private val _estado = MutableStateFlow(PreciosUiState(sedeId = guardado.get<Int>(SEDE), productoGraficoId = guardado.get<Int>(PRODUCTO)))
    val estado: StateFlow<PreciosUiState> = _estado.asStateFlow()

    private var carga: Job? = null
    private var cargaDeHistorial: Job? = null
    private var cargaDePropuestas: Job? = null
    private var cargaDeMercado: Job? = null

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
        cargarPropuestas()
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
        val sede = estado.sedes.firstOrNull { it.id == estado.sedeActiva }?.codigo.orEmpty()
        _estado.update { it.copy(dialogo = DialogoDePrecio(productoId, producto.nombre, vigente?.precio, sede = sede)) }
    }

    fun cerrarDialogo() = _estado.update { it.copy(dialogo = null) }

    fun mensajeMostrado() = _estado.update { it.copy(mensaje = null) }

    /** Vuelve a escribir precio y motivo (desde la confirmación o la doble escritura). */
    fun corregirPrecio() = _estado.update { e -> e.copy(dialogo = e.dialogo?.copy(paso = PasoDePrecio.DATOS, mensajeApi = null, error = null)) }

    /**
     * Fija el precio del combustible en la sede elegida, con su motivo. El precio son dígitos con coma o punto y hasta 2
     * decimales (sin signo ni exponente), mayor que cero; se envía con 2 decimales. Si ms-precios avisa que el precio se
     * aleja del actual, el diálogo pasa a confirmar el salto o a pedir el precio otra vez («repetido»), igual al subir
     * que al bajar: así un 16.50 escrito como 1.65 no llega a las terminales.
     */
    fun cambiarPrecio(texto: String, motivo: String, repetido: String? = null) {
        val estado = _estado.value
        val dialogo = estado.dialogo ?: return
        if (dialogo.enviando || estado.cambioBloqueado) return
        fun precioDe(t: String) = t.trim().let { if (FORMATO_DE_PRECIO.matches(it)) it.replace(',', '.').toBigDecimalOrNull() else null }
        val precio = precioDe(texto)
        if (precio == null || precio.signum() <= 0) {
            _estado.update { it.copy(dialogo = dialogo.copy(error = R.string.precios_invalido, mensajeApi = null)) }
            return
        }
        val razon = motivo.trim()
        if (razon.length !in MOTIVO_MINIMO..MOTIVO_MAXIMO) {
            _estado.update { it.copy(dialogo = dialogo.copy(error = R.string.precios_motivo_invalido, mensajeApi = null)) }
            return
        }
        val clave = estado.productos.firstOrNull { it.id == dialogo.productoId }?.clave
        if (clave.isNullOrBlank() || dialogo.sede.isBlank()) {
            _estado.update { it.copy(dialogo = dialogo.copy(error = R.string.precios_no_se_puede_cambiar, mensajeApi = null)) }
            return
        }
        val otraVez = if (dialogo.paso == PasoDePrecio.REPETIR) precioDe(repetido.orEmpty())?.setScale(2) else null
        if (dialogo.paso == PasoDePrecio.REPETIR && otraVez?.compareTo(precio.setScale(2)) != 0) {
            _estado.update { it.copy(dialogo = dialogo.copy(error = R.string.precios_no_coinciden)) }
            return
        }
        _estado.update { it.copy(dialogo = dialogo.copy(enviando = true, error = null)) }
        viewModelScope.launch {
            val confirmado = dialogo.paso != PasoDePrecio.DATOS
            when (val r = precios.fijarPrecio(dialogo.sede, clave, precio.setScale(2), razon, confirmado, otraVez)) {
                is Resultado.Exito -> {
                    _estado.update { it.copy(dialogo = null, mensaje = R.string.precios_cambiado) }
                    cargar(conPantallaDeCarga = false)
                }
                is Resultado.Fallo -> _estado.update {
                    val paso = when (r.confirmacion) {
                        "CONFIRMAR" -> PasoDePrecio.CONFIRMAR
                        "REPETIR" -> PasoDePrecio.REPETIR
                        else -> dialogo.paso
                    }
                    it.copy(dialogo = dialogo.copy(
                        enviando = false, paso = paso,
                        mensajeApi = r.mensaje.takeIf { r.error == ErrorCarga.REGLA },
                        error = if (r.error == ErrorCarga.REGLA && r.mensaje != null) null else textoDeError(r.error),
                    ))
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
            cargarPropuestas()
            cargarMercado()
        }
    }

    /**
     * Los últimos cálculos de ms-precios de la sede elegida. Va aparte de la carga de precios: si falla (error, 404, 5xx,
     * cuerpo ilegible) solo esa parte dice «Propuesta no disponible». Al recargar se conservan los de la misma sede.
     */
    private fun cargarPropuestas() {
        val sede = _estado.value.codigoSedeActiva ?: return
        cargaDePropuestas?.cancel()
        cargaDePropuestas = viewModelScope.launch {
            _estado.update {
                if (it.propuestas?.sede == sede && it.propuestas.estado == EstadoDePropuesta.LISTA) it
                else it.copy(propuestas = PropuestasDeSede(sede, EstadoDePropuesta.CARGANDO))
            }
            val nuevas = when (val r = precios.calculos(sede)) {
                is Resultado.Exito -> PropuestasDeSede(sede, EstadoDePropuesta.LISTA, r.dato)
                is Resultado.Fallo -> PropuestasDeSede(sede, EstadoDePropuesta.NO_DISPONIBLE)
            }
            // Una respuesta tardía de otra sede no pisa la elegida.
            _estado.update { if (it.codigoSedeActiva != sede) it else it.copy(propuestas = nuevas) }
        }
    }

    /** Las señales del día del panorama. No cancela una carga en curso; si falla o no hay señales, no hay tarjeta. */
    private fun cargarMercado() {
        val repositorio = panorama ?: return
        if (cargaDeMercado?.isActive == true) return
        cargaDeMercado = viewModelScope.launch {
            val senales = when (val r = repositorio.panorama()) {
                is Resultado.Exito -> r.dato.takeIf { it.disponible }?.senales?.filter { !it.tipo.isNullOrBlank() }?.takeIf { it.isNotEmpty() }
                is Resultado.Fallo -> null
            }
            _estado.update { it.copy(mercado = senales) }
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
        const val MOTIVO_MINIMO = 10   // lo que exige ms-precios
        const val MOTIVO_MAXIMO = 200
        const val SEDE = "sede"
        const val PRODUCTO = "producto"
        val VIGENCIA: Duration = Duration.ofSeconds(60)
        val FORMATO_DE_PRECIO = Regex("""\d{1,8}([.,]\d{1,2})?""")
    }
}

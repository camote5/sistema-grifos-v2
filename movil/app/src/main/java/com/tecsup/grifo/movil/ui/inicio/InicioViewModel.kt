package com.tecsup.grifo.movil.ui.inicio

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.AuthRepository
import com.tecsup.grifo.movil.datos.PanoramaRepository
import com.tecsup.grifo.movil.datos.PreciosRepository
import com.tecsup.grifo.movil.datos.ReportesRepository
import com.tecsup.grifo.movil.datos.Resultado
import com.tecsup.grifo.movil.datos.ResumenCompartido
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Inicio del dueño: indicadores de hoy por sede, avisos, ventas de la semana y precios de la sede. El resumen es el compartido del
 * panel; los precios se piden al entrar y al actualizar (cambian poco). La sede elegida se guarda en el
 * SavedStateHandle: sobrevive al giro de pantalla y a que Android cierre el proceso.
 */
class InicioViewModel(
    private val resumen: ResumenCompartido,
    private val precios: PreciosRepository,
    private val reportes: ReportesRepository,
    private val panorama: PanoramaRepository,
    auth: AuthRepository,
    private val guardado: SavedStateHandle = SavedStateHandle(),
    private val ahora: () -> Instant = Instant::now,
) : ViewModel() {

    private val _estado = MutableStateFlow(InicioUiState(sedeId = guardado.get<Int>(SEDE)))
    val estado: StateFlow<InicioUiState> = _estado.asStateFlow()

    private var cargaDePrecios: Job? = null
    private var cargaDeLaSemana: Job? = null
    private var ultimoIntentoDeLaSemana: java.time.Instant? = null
    private var ultimoIntentoDePrecios: java.time.Instant? = null
    private var cargaDelPanorama: Job? = null
    private var ultimoIntentoDelPanorama: java.time.Instant? = null

    init {
        viewModelScope.launch {
            resumen.estado.collect { r -> _estado.update { it.copy(cargando = r.cargando, resumen = r.resumen, error = r.error) } }
        }
        viewModelScope.launch {
            _estado.update { it.copy(nombre = auth.sesionVigente()?.nombre.orEmpty()) }
        }
        _estado.update { it.copy(hoy = hoyDeLima()) }
        viewModelScope.launch {
            resumen.refrescar()
            cargarPrecios()
        }
        cargarSemana()
        cargarPanorama()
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
            refrescarSemana()
            val ultimo = ultimoIntentoDelPanorama
            val vencido = ultimo == null || Duration.between(ultimo, ahora()) >= PULSO_DEL_PANORAMA
            if (vencido && cargaDelPanorama?.isActive != true) cargarPanorama()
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
            val semana = cargarSemana()
            val alertas = cargarPanorama()
            cargarPrecios().join()
            semana.join()
            alertas.join()
            _estado.update { it.copy(actualizando = false) }
        }
    }

    /**
     * Cada minuto (como los precios) y cuando cambia el día de Lima. El refresco de 10 s nunca cancela una carga en
     * curso, salvo que el día haya cambiado: entonces la que corre ya es de otro rango.
     */
    private fun refrescarSemana() {
        val dia = hoyDeLima()
        val cambioElDia = dia != _estado.value.hoy
        if (cambioElDia) _estado.update { it.copy(hoy = dia) }
        val intento = ultimoIntentoDeLaSemana
        val vencida = intento == null || Duration.between(intento, ahora()) > VIGENCIA_DE_PRECIOS
        if (cambioElDia || (vencida && cargaDeLaSemana?.isActive != true)) cargarSemana()
    }

    private fun hoyDeLima() = ahora().atZone(LIMA).toLocalDate()

    /**
     * Las ventas de los últimos 7 días de todas las sedes, una sola vez al entrar y al deslizar: elegir una sede solo
     * filtra estas mismas filas. Si falla se conservan las anteriores y, sin ninguna, no hay tarjeta; el resto de Inicio no depende de ella.
     */
    private fun cargarSemana(): Job {
        cargaDeLaSemana?.cancel()
        ultimoIntentoDeLaSemana = ahora()
        val trabajo = viewModelScope.launch {
            val dia = hoyDeLima()
            // Si falla se conservan las filas anteriores (como los precios); sin ninguna, no hay tarjeta.
            val (serie, dias) = coroutineScope {
                val s = async { reportes.serie(dia.minusDays(6), dia, null) }
                val d = async { reportes.totalesPorDia(dia.minusDays(6), dia, null) }
                s.await() to d.await()
            }
            if (serie is Resultado.Exito && dias is Resultado.Exito) {
                _estado.update { it.copy(serieDeLaSemana = serie.dato, diasDeLaSemana = dias.dato, hoy = dia) }
            } else {
                _estado.update { it.copy(hoy = dia) }
            }
        }
        cargaDeLaSemana = trabajo
        return trabajo
    }

    /**
     * Las alertas ALTAS de precios para la campana. Si el panorama no está disponible o falla, la campana queda como
     * sin él (solo las alertas de las estaciones) y no se muestra ningún error.
     */
    private fun cargarPanorama(): Job {
        cargaDelPanorama?.cancel()
        ultimoIntentoDelPanorama = ahora()
        val trabajo = viewModelScope.launch {
            val altas = when (val r = panorama.panorama()) {
                is Resultado.Exito -> if (r.dato.disponible) r.dato.alertas.count { it.gravedad.equals("ALTA", ignoreCase = true) }.toLong() else 0L
                is Resultado.Fallo -> 0L
            }
            _estado.update { it.copy(alertasDePrecios = altas) }
        }
        cargaDelPanorama = trabajo
        return trabajo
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
        // Un minuto, con 5 s de margen: con el pulso de 10 s, 60 exactos harían la consulta a los 70.
        val PULSO_DEL_PANORAMA: Duration = Duration.ofSeconds(55)
        val LIMA: java.time.ZoneId = java.time.ZoneId.of("America/Lima")
    }
}

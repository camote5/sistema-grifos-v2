package com.tecsup.grifo.movil.ui.ventas

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.PeriodoDeVentas
import com.tecsup.grifo.movil.datos.ReportesRepository
import com.tecsup.grifo.movil.datos.Resultado
import com.tecsup.grifo.movil.datos.ResumenCompartido
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Estadísticas de ventas por período (Hoy, Semana, Mes) y sede. «Hoy» usa el resumen compartido del panel (la misma
 * consulta que Inicio); los demás períodos, los reportes y la serie por día de la API. El período y la sede se guardan
 * en el SavedStateHandle para sobrevivir al giro y al cierre del proceso.
 *
 * Cada cambio de período o de sede cancela el pedido anterior y se ignora cualquier respuesta que ya no corresponda a
 * lo elegido: se ve solo la del último pedido. Si un pedido falla, se conservan los datos anteriores con su propio
 * rótulo, marcados como no actualizados.
 */
class VentasViewModel(
    private val resumen: ResumenCompartido,
    private val reportes: ReportesRepository,
    private val guardado: SavedStateHandle = SavedStateHandle(),
    private val hoy: () -> LocalDate = PeriodoDeVentas::hoyEnLima,
    private val ahora: () -> Instant = Instant::now,
) : ViewModel() {

    private val _estado = MutableStateFlow(estadoInicial())
    val estado: StateFlow<VentasUiState> = _estado.asStateFlow()

    private var trabajo: Job? = null
    private var trabajoPorSede: Job? = null
    private var ultimoIntento: Instant? = null

    init {
        viewModelScope.launch {
            resumen.estado.collect { r ->
                val sinSedes = _estado.value.sedes.isEmpty()
                _estado.update { it.copy(cargando = r.cargando, resumen = r.resumen, error = r.error) }
                // Las tarjetas por sede necesitan saber qué sedes hay: si llegan ahora, se piden.
                if (sinSedes && _estado.value.sedes.isNotEmpty()) cargarPorSede()
            }
        }
        refrescarResumen()
        cargar()
    }

    private fun estadoInicial(): VentasUiState {
        val dia = hoy()
        val periodo = PeriodoDeVentas.deCodigo(guardado.get<String>(PERIODO))?.takeUnless { it.esFuturo(dia) } ?: PeriodoDeVentas.Dia(dia)
        return VentasUiState(sedeId = guardado.get<Int>(SEDE), hoy = dia, periodo = periodo)
    }

    /** Hoy, la semana o el mes en curso. */
    fun elegirTipo(tipo: TipoDePeriodo) {
        val dia = hoy()
        fijar(periodo = when (tipo) {
            TipoDePeriodo.HOY -> PeriodoDeVentas.Dia(dia)
            TipoDePeriodo.SEMANA -> PeriodoDeVentas.Semana.de(dia)
            TipoDePeriodo.MES -> PeriodoDeVentas.Mes.de(dia)
        })
    }

    fun anterior() = fijar(periodo = _estado.value.periodo.anterior())

    /** No pasa del período en curso: el futuro no tiene ventas. */
    fun siguiente() {
        val actual = _estado.value
        if (actual.periodo.puedeAvanzar(actual.hoy)) fijar(periodo = actual.periodo.siguiente())
    }

    fun elegirSede(id: Int?) = fijar(sede = id)

    private fun fijar(periodo: PeriodoDeVentas = _estado.value.periodo, sede: Int? = _estado.value.sedeId) {
        val actual = _estado.value
        if (periodo == actual.periodo && sede == actual.sedeId) return
        guardado[PERIODO] = periodo.codigo()
        guardado[SEDE] = sede
        _estado.update { it.copy(periodo = periodo, sedeId = sede) }
        cargar()
    }

    /**
     * Al entrar y cada 10 s mientras se ve: el resumen en vivo no repite una consulta hecha hace pocos segundos, y el
     * reporte de un período que incluye hoy se vuelve a pedir pasado un minuto. Los períodos cerrados no cambian.
     */
    fun refrescar() {
        refrescarResumen()
        val dia = hoy()
        if (dia != _estado.value.hoy) {
            _estado.update { it.copy(hoy = dia, periodo = if (it.enVivo) PeriodoDeVentas.Dia(dia) else it.periodo) }
            guardado[PERIODO] = _estado.value.periodo.codigo()
            cargar()
            return
        }
        val actual = _estado.value
        val intento = ultimoIntento
        val vencido = intento == null || Duration.between(intento, ahora()) > VIGENCIA_DEL_REPORTE
        if (!actual.periodo.hasta().isBefore(actual.hoy) && vencido && trabajo?.isActive != true) cargar()
    }

    /** Deslizar para actualizar o Reintentar. */
    fun actualizar() {
        viewModelScope.launch {
            _estado.update { it.copy(actualizando = true) }
            resumen.refrescar(forzar = true)
            cargar().join()
            _estado.update { it.copy(actualizando = false) }
        }
    }

    private fun refrescarResumen() {
        viewModelScope.launch { resumen.refrescar() }
    }

    /** Un solo pedido a la vez: pedir otro cancela el anterior, y una respuesta que ya no es la elegida se descarta. */
    private fun cargar(): Job {
        trabajo?.cancel()
        val periodo = _estado.value.periodo
        val sede = _estado.value.sedeId
        ultimoIntento = ahora()
        val nuevo = viewModelScope.launch {
            _estado.update { it.copy(cargandoPeriodo = true, errorPeriodo = null) }
            val (reporte, serie, dias) = coroutineScope {
                val r = async { reportes.reporte(periodo, sede) }
                val s = async { reportes.serie(periodo.desde(), periodo.hasta(), sede) }
                // El total por día lo da la API; un día suelto no lo necesita (sus barras salen de la serie).
                val d = async {
                    if (periodo.desde() == periodo.hasta()) Resultado.Exito(emptyList())
                    else reportes.totalesPorDia(periodo.desde(), periodo.hasta(), sede)
                }
                Triple(r.await(), s.await(), d.await())
            }
            val elegido = _estado.value
            if (elegido.periodo != periodo || elegido.sedeId != sede) return@launch
            when {
                reporte is Resultado.Fallo -> _estado.update { it.copy(cargandoPeriodo = false, errorPeriodo = reporte.error) }
                serie is Resultado.Fallo -> _estado.update { it.copy(cargandoPeriodo = false, errorPeriodo = serie.error) }
                dias is Resultado.Fallo -> _estado.update { it.copy(cargandoPeriodo = false, errorPeriodo = dias.error) }
                reporte is Resultado.Exito && serie is Resultado.Exito && dias is Resultado.Exito -> _estado.update {
                    it.copy(datos = DatosDePeriodo(periodo, sede, reporte.dato, serie.dato, dias.dato, ahora()), cargandoPeriodo = false, errorPeriodo = null)
                }
            }
        }
        trabajo = nuevo
        cargarPorSede()
        return nuevo
    }

    /**
     * Con «Todas», el reporte del período de cada sede (con su estacionId) para las tarjetas por sede. Va aparte: si
     * falla, solo las tarjetas lo dicen. Un pedido a la vez; una respuesta de otro período se descarta.
     */
    private fun cargarPorSede() {
        val elegido = _estado.value
        val periodo = elegido.periodo
        val sedes = elegido.sedes
        if (elegido.sedeId != null || sedes.isEmpty()) return
        trabajoPorSede?.cancel()
        trabajoPorSede = viewModelScope.launch {
            val respuestas = coroutineScope { sedes.map { s -> async { s.id to reportes.reporte(periodo, s.id) } }.map { it.await() } }
            if (_estado.value.periodo != periodo) return@launch
            val fallo = respuestas.firstNotNullOfOrNull { (it.second as? Resultado.Fallo)?.error }
            _estado.update {
                when {
                    fallo == null -> it.copy(errorPorSede = null, porSede = ReportesPorSede(periodo,
                        respuestas.associate { (id, r) -> id to (r as Resultado.Exito).dato }))
                    it.porSede?.periodo == periodo -> it
                    else -> it.copy(errorPorSede = fallo)
                }
            }
        }
    }

    private companion object {
        const val SEDE = "sede"
        const val PERIODO = "periodo"
        val VIGENCIA_DEL_REPORTE: Duration = Duration.ofSeconds(60)
    }
}

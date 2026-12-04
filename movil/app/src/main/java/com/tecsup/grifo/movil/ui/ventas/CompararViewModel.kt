package com.tecsup.grifo.movil.ui.ventas

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.PeriodoDeVentas
import com.tecsup.grifo.movil.datos.ReportesRepository
import com.tecsup.grifo.movil.datos.Resultado
import com.tecsup.grifo.movil.datos.remoto.dto.MesesDto
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * «Comparar» de Ventas: dos meses, dos años o el ranking de sedes en los últimos 3, 6 o 12 meses, con
 * `GET /api/v1/reportes/meses` del centro. Nada se pide hasta abrir la vista. Un pedido a la vez (el último gana).
 * Si la ruta aún no existe (404, o 403 por la regla del centro que niega lo desconocido) se dice «Comparación no
 * disponible todavía»; otro error muestra su texto con «Reintentar». Lo elegido se guarda en el SavedStateHandle.
 */
class CompararViewModel(
    private val reportes: ReportesRepository,
    private val guardado: SavedStateHandle = SavedStateHandle(),
    private val hoy: () -> LocalDate = PeriodoDeVentas::hoyEnLima,
) : ViewModel() {

    private val _estado = MutableStateFlow(estadoInicial())
    val estado: StateFlow<CompararUiState> = _estado.asStateFlow()

    private var trabajo: Job? = null

    private fun estadoInicial(): CompararUiState {
        val base = CompararUiState(mesActual = YearMonth.from(hoy()))
        fun mes(clave: String) = guardado.get<String>(clave)?.let { runCatching { YearMonth.parse(it) }.getOrNull() }?.takeIf { it <= base.mesActual }
        return base.copy(
            tipo = guardado.get<String>(TIPO)?.let { t -> TipoDeComparacion.entries.firstOrNull { it.name == t } } ?: base.tipo,
            mesA = mes(MES_A) ?: base.mesA,
            mesB = mes(MES_B) ?: base.mesB,
            anioA = guardado.get<Int>(ANIO_A)?.takeIf { it <= base.mesActual.year } ?: base.anioA,
            anioB = guardado.get<Int>(ANIO_B)?.takeIf { it <= base.mesActual.year } ?: base.anioB,
            rango = guardado.get<Int>(RANGO)?.takeIf { it in RANGOS } ?: base.rango,
        )
    }

    /** Al abrir la vista: pide lo elegido si aún no llegó (o si falló). */
    fun abrir() {
        val e = _estado.value
        if (!e.hayDatos && !e.cargando) cargar()
    }

    fun elegirTipo(tipo: TipoDeComparacion) = cambiar { it.copy(tipo = tipo) }

    fun moverMesA(meses: Long) = cambiar { e -> e.copy(mesA = e.mesA.plusMonths(meses).coerceAtMost(e.mesActual)) }
    fun moverMesB(meses: Long) = cambiar { e -> e.copy(mesB = e.mesB.plusMonths(meses).coerceAtMost(e.mesActual)) }
    fun moverAnioA(anios: Int) = cambiar { e -> e.copy(anioA = (e.anioA + anios).coerceAtMost(e.mesActual.year)) }
    fun moverAnioB(anios: Int) = cambiar { e -> e.copy(anioB = (e.anioB + anios).coerceAtMost(e.mesActual.year)) }

    fun elegirRango(meses: Int) {
        if (meses in RANGOS) cambiar { it.copy(rango = meses) }
    }

    /** La sede de las barras por mes en Años: no pide nada (la respuesta trae todas las sedes). */
    fun elegirSedeDeAnios(id: Int) = _estado.update { it.copy(sedeDeAnios = id) }

    fun reintentar() = cargar()

    private fun cambiar(cambio: (CompararUiState) -> CompararUiState) {
        val antes = _estado.value
        val despues = cambio(antes)
        if (despues == antes) return
        guardado[TIPO] = despues.tipo.name
        guardado[MES_A] = despues.mesA.toString()
        guardado[MES_B] = despues.mesB.toString()
        guardado[ANIO_A] = despues.anioA
        guardado[ANIO_B] = despues.anioB
        guardado[RANGO] = despues.rango
        _estado.value = despues
        if (!despues.hayDatos) cargar()
        else {
            trabajo?.cancel()
            _estado.update { it.copy(error = null, cargando = false, noDisponible = false) }
        }
    }

    /** Pide lo que falta de la opción elegida; cancela el pedido anterior y descarta una respuesta que ya no corresponde. */
    private fun cargar() {
        trabajo?.cancel()
        val e = _estado.value
        trabajo = viewModelScope.launch {
            _estado.update { it.copy(cargando = true, error = null, noDisponible = false) }
            when (e.tipo) {
                TipoDeComparacion.MESES -> {
                    val (a, b) = dos({ reportes.meses(e.mesA, e.mesA) }, { reportes.meses(e.mesB, e.mesB) })
                    terminar(a, b) { x, y -> copy(meses = DatosDeMeses(e.mesA, e.mesB, x, y)) }
                }
                TipoDeComparacion.ANIOS -> {
                    val (a, b) = dos({ reportes.meses(YearMonth.of(e.anioA, 1), YearMonth.of(e.anioA, 12)) },
                        { reportes.meses(YearMonth.of(e.anioB, 1), YearMonth.of(e.anioB, 12)) })
                    terminar(a, b) { x, y -> copy(anios = DatosDeAnios(e.anioA, e.anioB, x, y)) }
                }
                TipoDeComparacion.SEDES -> {
                    val hasta = e.mesActual
                    val desde = hasta.minusMonths((e.rango - 1).toLong())
                    val r = reportes.meses(desde, hasta)
                    terminar(r, r) { x, _ -> copy(sedes = DatosDeSedes(e.rango, desde, hasta, x)) }
                }
            }
        }
    }

    private suspend fun dos(a: suspend () -> Resultado<MesesDto>, b: suspend () -> Resultado<MesesDto>) = coroutineScope {
        val x = async { a() }
        val y = async { b() }
        x.await() to y.await()
    }

    private inline fun terminar(a: Resultado<MesesDto>, b: Resultado<MesesDto>,
        crossinline guardar: CompararUiState.(MesesDto, MesesDto) -> CompararUiState) {
        val fallo = (a as? Resultado.Fallo) ?: (b as? Resultado.Fallo)
        _estado.update {
            if (fallo != null) it.copy(cargando = false, error = fallo.error, noDisponible = rutaAusente(fallo))
            else it.guardar((a as Resultado.Exito).dato, (b as Resultado.Exito).dato).copy(cargando = false, error = null, noDisponible = false)
        }
    }

    companion object {
        val RANGOS = listOf(3, 6, 12)

        /** La ruta aún no existe en el centro: 404, 405 o 501, o 403 porque su seguridad niega toda ruta que no conoce. */
        fun rutaAusente(fallo: Resultado.Fallo): Boolean = fallo.error != ErrorCarga.SESION_VENCIDA && fallo.codigo in setOf(403, 404, 405, 501)

        private const val TIPO = "comparar_tipo"
        private const val MES_A = "comparar_mes_a"
        private const val MES_B = "comparar_mes_b"
        private const val ANIO_A = "comparar_anio_a"
        private const val ANIO_B = "comparar_anio_b"
        private const val RANGO = "comparar_rango"
    }
}

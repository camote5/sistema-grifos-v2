package com.tecsup.grifo.movil.ui.despachos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecsup.grifo.movil.datos.DespachoRepository
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.PuestoRepository
import com.tecsup.grifo.movil.datos.Resultado
import com.tecsup.grifo.movil.datos.ResultadoDespacho
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Registro de despachos desde la isla (GRIFO-38): la app envía, la API calcula y confirma. */
class DespachosViewModel(
    private val puestos: PuestoRepository,
    private val despachos: DespachoRepository,
    private val nuevoUuid: () -> String = { UUID.randomUUID().toString() },
) : ViewModel() {

    private val _estado = MutableStateFlow(DespachosUiState())
    val estado: StateFlow<DespachosUiState> = _estado.asStateFlow()

    /** Carga el puesto, sus mangueras activas y los despachos de hoy en ellas. */
    fun cargar() {
        viewModelScope.launch {
            val puesto = puestos.puestoActual()
            if (puesto == null) {
                _estado.update { it.copy(cargando = false, puesto = null) }
                return@launch
            }
            when (val islas = puestos.islasDisponibles()) {
                is Resultado.Fallo -> _estado.update { it.copy(cargando = false, puesto = puesto, error = islas.error) }
                is Resultado.Exito -> {
                    val mangueras = islas.datos.flatMap { it.surtidores }.firstOrNull { it.id == puesto.surtidorId }
                        ?.mangueras.orEmpty()
                    _estado.update {
                        it.copy(cargando = false, puesto = puesto, mangueras = mangueras, error = null,
                            mangueraElegida = it.mangueraElegida?.takeIf { id -> mangueras.any { m -> m.id == id } }
                                ?: mangueras.singleOrNull()?.id)
                    }
                    actualizarDeHoy()
                }
            }
        }
    }

    /** Otra manguera u otros galones son otro despacho: se descarta el uuid pendiente. */
    fun elegirManguera(id: Int) = _estado.update { it.copy(mangueraElegida = id, uuidPendiente = null, mensajeApi = null) }

    fun cambiarGalones(texto: String) =
        _estado.update { it.copy(galonesTexto = texto, uuidPendiente = null, mensajeApi = null, confirmacion = null) }

    fun registrar() {
        val actual = _estado.value
        val manguera = actual.mangueraElegida ?: return
        val galones = actual.galones ?: return
        if (actual.enviando) return
        val uuid = actual.uuidPendiente ?: nuevoUuid()
        _estado.update { it.copy(enviando = true, uuidPendiente = uuid, mensajeApi = null, error = null, confirmacion = null) }
        viewModelScope.launch {
            when (val resultado = despachos.registrar(uuid, manguera, galones)) {
                is ResultadoDespacho.Registrado -> {
                    _estado.update {
                        it.copy(enviando = false, uuidPendiente = null, confirmacion = resultado.despacho, galonesTexto = "")
                    }
                    actualizarDeHoy()
                }
                // La API lo rechazó: no se guardó nada, el próximo intento es un despacho nuevo.
                is ResultadoDespacho.ReglaDeNegocio ->
                    _estado.update { it.copy(enviando = false, uuidPendiente = null, mensajeApi = resultado.mensaje) }
                // Sin respuesta no se sabe si llegó: se conserva el uuid para reintentar sin duplicar.
                is ResultadoDespacho.Fallo -> _estado.update { it.copy(enviando = false, error = resultado.error) }
            }
        }
    }

    private suspend fun actualizarDeHoy() {
        val ids = _estado.value.mangueras.map { it.id }.toSet()
        when (val resultado = despachos.deHoy(ids)) {
            is Resultado.Exito -> _estado.update { it.copy(deHoy = resultado.datos) }
            is Resultado.Fallo -> if (resultado.error == ErrorCarga.SESION_VENCIDA) _estado.update { it.copy(error = resultado.error) }
        }
    }
}

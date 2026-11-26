package com.tecsup.grifo.movil.datos

import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Avisa a la navegación que la sesión venció (la API respondió 401). Varias llamadas pueden fallar a la vez:
 * el aviso sale una sola vez hasta que se inicie sesión de nuevo, así la app no navega al ingreso en bucle.
 */
class ControlDeSesion {

    private val canal = Channel<Unit>(Channel.CONFLATED)
    private val avisada = AtomicBoolean(false)

    /** Un elemento por cada vez que hay que volver al ingreso. */
    val vencida: Flow<Unit> = canal.receiveAsFlow()

    fun alVencer() {
        if (avisada.compareAndSet(false, true)) canal.trySend(Unit)
    }

    /** Con una sesión nueva, un próximo 401 vuelve a avisar. */
    fun alIniciarSesion() = avisada.set(false)

    /** Al cerrar sesión por decisión del usuario no hace falta avisar nada más. */
    fun alCerrarSesion() = avisada.set(true)
}

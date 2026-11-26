package com.tecsup.grifo.movil.ui.componentes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

private const val CADA_MILLIS = 10_000L

/** Avisa una vez cada vez que la pantalla pasa a verse (al entrar y al volver de segundo plano), sin repetir. */
@Composable
fun AlEntrar(alEntrar: () -> Unit) {
    val ciclo = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(ciclo) {
        ciclo.repeatOnLifecycle(Lifecycle.State.STARTED) { alEntrar() }
    }
}

/**
 * Pide actualizar al entrar a la pantalla, al volver de segundo plano y cada 10 s mientras se ve. Con la
 * pantalla apagada o la app en segundo plano no consulta nada.
 */
@Composable
fun ActualizarCada10Segundos(alActualizar: () -> Unit) {
    val ciclo = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(ciclo) {
        ciclo.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                alActualizar()
                delay(CADA_MILLIS)
            }
        }
    }
}

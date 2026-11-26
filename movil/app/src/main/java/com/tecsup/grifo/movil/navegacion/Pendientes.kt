package com.tecsup.grifo.movil.navegacion

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.tecsup.grifo.movil.ui.componentes.CabeceraOscura

/** Provisional: la cabecera de una sección que se construye en una tarea posterior de este plan. */
@Composable
internal fun SeccionEnConstruccion(titulo: Int, perfil: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        CabeceraOscura(stringResource(titulo), acciones = { perfil() })
    }
}

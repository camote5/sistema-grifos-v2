package com.tecsup.grifo.movil.ui.resumen

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.remoto.dto.ResumenEjecutivoDto
import com.tecsup.grifo.movil.ui.componentes.AvisoDeError
import com.tecsup.grifo.movil.ui.estacion.EstacionViewModel

/** Muestra el contenido cuando hay resumen; si no, la carga o el error. Lo usan varias pestañas. */
@Composable
fun ConResumen(estado: ResumenUiState, alReintentar: () -> Unit, contenido: @Composable (ResumenEjecutivoDto) -> Unit) {
    val resumen = estado.resumen
    when {
        resumen != null -> contenido(resumen)
        estado.cargando -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else -> Column(Modifier.padding(18.dp)) {
            AvisoDeError(EstacionViewModel.mensajeDe(estado.error ?: ErrorCarga.DESCONOCIDO), alReintentar)
        }
    }
}

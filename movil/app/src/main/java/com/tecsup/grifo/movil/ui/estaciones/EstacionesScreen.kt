package com.tecsup.grifo.movil.ui.estaciones

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tecsup.grifo.movil.ui.componentes.TarjetaEstacion
import com.tecsup.grifo.movil.ui.resumen.ConResumen
import com.tecsup.grifo.movil.ui.resumen.ResumenViewModel
import com.tecsup.grifo.movil.ui.theme.Suave

/** Pestaña Estaciones: todas las estaciones; al tocar una se abre su monitor. */
@Composable
fun EstacionesScreen(viewModel: ResumenViewModel, alAbrirEstacion: (Int) -> Unit) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    ConResumen(estado, viewModel::refrescar) { resumen ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text("Estaciones", fontWeight = FontWeight.Bold, fontSize = 26.sp)
                Text("Toca una estación para ver sus niveles, islas y ventas en vivo, o para bloquearla.",
                    color = Suave, fontSize = 13.sp)
            }
            items(resumen.detalle, key = { it.estacionId }) { TarjetaEstacion(it) { alAbrirEstacion(it.estacionId) } }
        }
    }
}

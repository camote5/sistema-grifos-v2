package com.tecsup.grifo.movil.ui.seleccion

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.IslaDisponible
import com.tecsup.grifo.movil.datos.SurtidorDisponible
import com.tecsup.grifo.movil.ui.theme.GrifoTheme

@Composable
fun SeleccionIslaScreen(viewModel: SeleccionIslaViewModel, alTerminar: () -> Unit, alVencerSesion: () -> Unit) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    LaunchedEffect(estado.eleccionGuardada) {
        if (estado.eleccionGuardada) alTerminar()
    }
    SeleccionIslaContenido(estado, viewModel::elegir, viewModel::cargar, alVencerSesion)
}

@Composable
fun SeleccionIslaContenido(
    estado: SeleccionIslaUiState,
    alElegir: (IslaDisponible, SurtidorDisponible) -> Unit,
    alReintentar: () -> Unit,
    alVencerSesion: () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.seleccion_titulo), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.seleccion_ayuda), style = MaterialTheme.typography.bodyMedium)
        when {
            estado.cargando -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            estado.error == ErrorCarga.SESION_VENCIDA -> Aviso(R.string.error_sesion_vencida, R.string.volver_a_entrar, alVencerSesion)
            estado.error == ErrorCarga.SIN_CONEXION -> Aviso(R.string.error_sin_conexion, R.string.reintentar, alReintentar)
            estado.error != null -> Aviso(R.string.error_desconocido, R.string.reintentar, alReintentar)
            estado.islas.isEmpty() -> Text(stringResource(R.string.seleccion_sin_islas))
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(estado.islas, key = { it.id }) { isla -> TarjetaIsla(isla, estado.surtidorElegidoId, alElegir) }
            }
        }
    }
}

@Composable
private fun TarjetaIsla(isla: IslaDisponible, elegidoId: Int?, alElegir: (IslaDisponible, SurtidorDisponible) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${isla.codigo} · ${isla.nombre}", style = MaterialTheme.typography.titleLarge)
            isla.surtidores.forEach { surtidor ->
                OutlinedCard(onClick = { alElegir(isla, surtidor) }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        val elegido = surtidor.id == elegidoId
                        Text(
                            stringResource(if (elegido) R.string.seleccion_surtidor_actual else R.string.seleccion_surtidor, surtidor.codigo),
                            style = MaterialTheme.typography.titleMedium,
                            color = if (elegido) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                        Text(surtidor.productos.joinToString(" · ").ifEmpty { stringResource(R.string.seleccion_sin_mangueras) },
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun Aviso(mensaje: Int, accion: Int, alPulsar: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(mensaje), color = MaterialTheme.colorScheme.error)
        Button(onClick = alPulsar) { Text(stringResource(accion)) }
    }
}

@Preview(showBackground = true)
@Composable
private fun SeleccionIslaPreview() {
    val isla = IslaDisponible(1, "I1", "Isla 1", listOf(SurtidorDisponible(3, "S1", listOf("Gasohol 90", "Diésel B5"), emptyList())))
    GrifoTheme { SeleccionIslaContenido(SeleccionIslaUiState(cargando = false, islas = listOf(isla)), { _, _ -> }, {}, {}) }
}

package com.tecsup.grifo.movil.ui.turno

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.PuestoTrabajo
import com.tecsup.grifo.movil.ui.componentes.PantallaDeSeccion
import com.tecsup.grifo.movil.ui.theme.GrifoTheme

/** Sección Turno: dónde trabaja el playero, y el acceso a elegir o cambiar su puesto. */
@Composable
fun TurnoScreen(viewModel: TurnoViewModel, alElegirPuesto: () -> Unit) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.recargar()
        onPauseOrDispose { }
    }
    TurnoContenido(estado, alElegirPuesto)
}

@Composable
fun TurnoContenido(estado: TurnoUiState, alElegirPuesto: () -> Unit) {
    PantallaDeSeccion(stringResource(R.string.seccion_turno)) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.turno_puesto), style = MaterialTheme.typography.titleMedium)
                val puesto = estado.puesto
                if (puesto == null) {
                    Text(stringResource(R.string.turno_sin_puesto), style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text(stringResource(R.string.turno_isla, puesto.islaCodigo, puesto.islaNombre),
                        style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(R.string.turno_surtidor, puesto.surtidorCodigo),
                        style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        if (!estado.cargando) {
            if (estado.puesto == null) {
                Button(onClick = alElegirPuesto, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.turno_elegir))
                }
            } else {
                OutlinedButton(onClick = alElegirPuesto, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.turno_cambiar))
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun TurnoPreview() {
    GrifoTheme { TurnoContenido(TurnoUiState(false, PuestoTrabajo(1, "I1", "Isla 1", 3, "S1"))) {} }
}

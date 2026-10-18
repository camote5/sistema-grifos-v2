package com.tecsup.grifo.movil.ui.turno

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.ui.componentes.PantallaDeSeccion
import com.tecsup.grifo.movil.ui.theme.GrifoTheme

/** Sección Turno: dónde trabaja el playero. La elección de isla y surtidor es GRIFO-36. */
@Composable
fun TurnoScreen() {
    PantallaDeSeccion(stringResource(R.string.seccion_turno)) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.turno_puesto), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.turno_sin_puesto), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun TurnoPreview() {
    GrifoTheme { TurnoScreen() }
}

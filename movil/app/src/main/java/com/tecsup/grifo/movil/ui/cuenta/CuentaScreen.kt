package com.tecsup.grifo.movil.ui.cuenta

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.ui.componentes.PantallaDeSeccion
import com.tecsup.grifo.movil.ui.theme.GrifoTheme

@Composable
fun CuentaScreen(viewModel: CuentaViewModel, alCerrarSesion: () -> Unit) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    LaunchedEffect(estado.sesionCerrada) {
        if (estado.sesionCerrada) alCerrarSesion()
    }
    CuentaContenido(estado, viewModel::cerrarSesion)
}

@Composable
fun CuentaContenido(estado: CuentaUiState, alCerrarSesion: () -> Unit) {
    PantallaDeSeccion(stringResource(R.string.seccion_cuenta)) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(estado.username, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.cuenta_rol, estado.rol), style = MaterialTheme.typography.bodyMedium)
            }
        }
        OutlinedButton(onClick = alCerrarSesion, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.cerrar_sesion))
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun CuentaPreview() {
    GrifoTheme { CuentaContenido(CuentaUiState("juan.isla", "PLAYERO")) {} }
}

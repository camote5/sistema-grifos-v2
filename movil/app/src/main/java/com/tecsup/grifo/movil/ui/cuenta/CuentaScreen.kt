package com.tecsup.grifo.movil.ui.cuenta

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tecsup.grifo.movil.BuildConfig
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.ui.componentes.Formato
import com.tecsup.grifo.movil.ui.componentes.CabeceraOscura
import com.tecsup.grifo.movil.ui.componentes.TarjetaGrifo
import com.tecsup.grifo.movil.ui.theme.GrifoTheme
import com.tecsup.grifo.movil.ui.theme.Peligro
import com.tecsup.grifo.movil.ui.theme.TextoSecundario

/** Cuenta: quién inició sesión, el servidor y el cierre de sesión. Se abre desde el menú de perfil. */
@Composable
fun CuentaScreen(viewModel: CuentaViewModel, alVolver: () -> Unit, alCerrarSesion: () -> Unit) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    LaunchedEffect(estado.sesionCerrada) {
        if (estado.sesionCerrada) alCerrarSesion()
    }
    CuentaContenido(estado, alVolver, viewModel::cerrarSesion)
}

@Composable
fun CuentaContenido(estado: CuentaUiState, alVolver: () -> Unit, alCerrarSesion: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        CabeceraOscura(stringResource(R.string.seccion_ajustes), alVolver = alVolver)
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            TarjetaGrifo(Modifier.fillMaxWidth()) {
                Text(estado.nombre, style = MaterialTheme.typography.titleMedium)
                Text("${estado.username} · ${Formato.rol(estado.rol)}", color = TextoSecundario, style = MaterialTheme.typography.bodyMedium)
            }
            TarjetaGrifo(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ajustes_servidor), style = MaterialTheme.typography.titleSmall)
                Text(BuildConfig.API_BASE_URL, color = TextoSecundario, style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.ajustes_sincronizacion), color = TextoSecundario, style = MaterialTheme.typography.bodyMedium)
            }
            OutlinedButton(onClick = alCerrarSesion, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.cerrar_sesion), color = Peligro, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun CuentaPreview() {
    GrifoTheme { CuentaContenido(CuentaUiState("maria.vargas", "María Vargas", "DUENO"), {}, {}) }
}

package com.tecsup.grifo.movil.ui.cuenta

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tecsup.grifo.movil.BuildConfig
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.ui.componentes.Formato
import com.tecsup.grifo.movil.ui.componentes.Tarjeta
import com.tecsup.grifo.movil.ui.theme.GrifoTheme
import com.tecsup.grifo.movil.ui.theme.Rojo
import com.tecsup.grifo.movil.ui.theme.Suave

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
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(stringResource(R.string.seccion_ajustes), fontWeight = FontWeight.Bold, fontSize = 26.sp)
        Tarjeta(Modifier.fillMaxWidth()) {
            Text(estado.nombre, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
            Text("${estado.username} · ${Formato.rol(estado.rol)}", color = Suave)
        }
        Tarjeta(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.ajustes_servidor), fontWeight = FontWeight.SemiBold)
            Text(BuildConfig.API_BASE_URL, color = Suave, fontSize = 13.sp)
            Text(stringResource(R.string.ajustes_sincronizacion), color = Suave, fontSize = 13.sp)
        }
        OutlinedButton(onClick = alCerrarSesion, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.cerrar_sesion), color = Rojo)
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun CuentaPreview() {
    GrifoTheme { CuentaContenido(CuentaUiState("maria.vargas", "María Vargas", "DUENO")) {} }
}

package com.tecsup.grifo.movil.ui.componentes

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.ui.theme.GrifoTheme
import com.tecsup.grifo.movil.ui.theme.TextoSecundario

/**
 * Lo que se ve mientras no hay contenido: cargando, error con "Reintentar" o vacío. Si hay contenido
 * (cargando = false, sin error ni vacío) dibuja contenido(). Nunca deja la pantalla en blanco.
 */
@Composable
fun EstadoDeCarga(
    cargando: Boolean,
    @StringRes error: Int?,
    @StringRes vacio: Int?,
    alReintentar: () -> Unit,
    modifier: Modifier = Modifier,
    contenido: @Composable () -> Unit,
) {
    when {
        cargando -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        error != null -> MensajeCentrado(stringResource(error), modifier, stringResource(R.string.reintentar), alReintentar)
        vacio != null -> MensajeCentrado(stringResource(vacio), modifier)
        else -> contenido()
    }
}

@Composable
private fun MensajeCentrado(texto: String, modifier: Modifier, accion: String? = null, alAccionar: () -> Unit = {}) {
    MensajeDeEstado(texto, modifier.fillMaxSize(), accion, alAccionar)
}

/** El mensaje de un estado (error, vacío) con su botón; sin tamaño propio, para ir dentro de una lista que se desplaza. */
@Composable
fun MensajeDeEstado(texto: String, modifier: Modifier = Modifier, accion: String? = null, alAccionar: () -> Unit = {}) {
    Column(modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(texto, color = TextoSecundario, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        if (accion != null) Button(onClick = alAccionar, modifier = Modifier.heightIn(min = 48.dp)) { Text(accion) }
    }
}

/** El indicador de carga, sin tamaño propio, para ir dentro de una lista que se desplaza. */
@Composable
fun CargandoEnLista(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Preview(showBackground = true)
@Composable
private fun ErrorPreview() {
    GrifoTheme { EstadoDeCarga(false, R.string.error_sin_conexion, null, {}) { } }
}

@Preview(showBackground = true)
@Composable
private fun VacioPreview() {
    GrifoTheme { EstadoDeCarga(false, null, R.string.ventas_vacio, {}) { } }
}

/** El texto que explica un error de carga. Un REGLA trae su propio mensaje de la API, que se muestra aparte. */
@StringRes
fun textoDeError(error: ErrorCarga): Int = when (error) {
    ErrorCarga.SIN_CONEXION -> R.string.error_sin_conexion
    ErrorCarga.SESION_VENCIDA -> R.string.error_sesion_vencida
    ErrorCarga.REGLA, ErrorCarga.DESCONOCIDO -> R.string.error_desconocido
}

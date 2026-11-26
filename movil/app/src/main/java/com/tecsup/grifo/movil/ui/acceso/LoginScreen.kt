package com.tecsup.grifo.movil.ui.acceso

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.ErrorAcceso
import com.tecsup.grifo.movil.ui.componentes.CabeceraOscura
import com.tecsup.grifo.movil.ui.componentes.TarjetaGrifo
import com.tecsup.grifo.movil.ui.theme.GrifoTheme
import com.tecsup.grifo.movil.ui.theme.Peligro

@Composable
fun LoginScreen(viewModel: LoginViewModel, alIniciarSesion: () -> Unit) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    LaunchedEffect(estado.sesionIniciada) {
        if (estado.sesionIniciada) alIniciarSesion()
    }
    LoginContenido(estado, viewModel::cambiarUsuario, viewModel::cambiarContrasena, viewModel::iniciarSesion)
}

/** Sin estado propio: dibuja lo que manda el ViewModel y le avisa de cada evento. */
@Composable
fun LoginContenido(
    estado: LoginUiState,
    alCambiarUsuario: (String) -> Unit,
    alCambiarContrasena: (String) -> Unit,
    alEnviar: () -> Unit,
) {
    val foco = LocalFocusManager.current
    // Al enviar se cierra el teclado, para que el mensaje de la API quede a la vista.
    val enviar = {
        foco.clearFocus()
        alEnviar()
    }
    // Con el teclado abierto, el formulario se recorta sobre él y se puede desplazar: el botón y
    // los errores nunca quedan tapados.
    Column(Modifier.fillMaxSize().imePadding()) {
        CabeceraOscura(stringResource(R.string.login_titulo), subtitulo = stringResource(R.string.login_subtitulo))
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
            TarjetaGrifo(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = estado.username,
                    onValueChange = alCambiarUsuario,
                    label = { Text(stringResource(R.string.login_usuario)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = estado.password,
                    onValueChange = alCambiarContrasena,
                    label = { Text(stringResource(R.string.login_contrasena)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { enviar() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                val mensaje = when {
                    estado.faltanDatos -> stringResource(R.string.login_faltan_datos)
                    estado.error != null -> stringResource(textoDe(estado.error))
                    else -> null
                }
                if (mensaje != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(mensaje, color = Peligro, style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(20.dp))
                Button(onClick = enviar, enabled = estado.puedeEnviar, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    if (estado.cargando) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                    } else {
                        Text(stringResource(R.string.login_entrar), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

private fun textoDe(error: ErrorAcceso): Int = when (error) {
    ErrorAcceso.CREDENCIALES -> R.string.login_error_credenciales
    ErrorAcceso.ROL_NO_PERMITIDO -> R.string.login_error_rol
    ErrorAcceso.SIN_CONEXION -> R.string.error_sin_conexion
    ErrorAcceso.DESCONOCIDO -> R.string.error_desconocido
}

@Preview(showBackground = true)
@Composable
private fun LoginPreview() {
    GrifoTheme {
        LoginContenido(LoginUiState(username = "maria.vargas", error = ErrorAcceso.CREDENCIALES), {}, {}, {})
    }
}

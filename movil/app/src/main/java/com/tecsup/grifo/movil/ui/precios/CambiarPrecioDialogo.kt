package com.tecsup.grifo.movil.ui.precios

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.ui.theme.GrifoTheme
import com.tecsup.grifo.movil.ui.theme.Peligro
import com.tecsup.grifo.movil.ui.theme.TextoSecundario
import java.math.BigDecimal

/**
 * Diálogo de «Cambiar precio». El precio es un texto que el ViewModel valida (hasta 2 decimales). Si la API dijo que
 * los precios los publica ms-precios (bloqueado), muestra ese mensaje y solo deja cerrar: no hay forma de reintentar.
 * Lo escrito sobrevive al giro de pantalla.
 */
@Composable
fun CambiarPrecioDialogo(
    dialogo: DialogoDePrecio,
    bloqueado: Boolean,
    alGuardar: (String) -> Unit,
    alCerrar: () -> Unit,
) {
    var texto by rememberSaveable(dialogo.productoId) { mutableStateOf(dialogo.precioActual?.toPlainString().orEmpty()) }
    AlertDialog(
        onDismissRequest = { if (!dialogo.enviando) alCerrar() },
        title = { Text(stringResource(R.string.precios_dialogo_titulo, dialogo.producto)) },
        text = {
            Column {
                Text(stringResource(R.string.precios_dialogo_ayuda), color = TextoSecundario, style = MaterialTheme.typography.bodyMedium)
                if (!bloqueado) {
                    OutlinedTextField(
                        value = texto, onValueChange = { texto = it },
                        label = { Text(stringResource(R.string.precios_dialogo_campo)) },
                        singleLine = true, isError = dialogo.error != null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { alGuardar(texto) }),
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    )
                }
                val mensaje = dialogo.mensajeApi ?: dialogo.error?.let { stringResource(it) }
                if (mensaje != null) {
                    Text(mensaje, color = Peligro, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
                }
            }
        },
        confirmButton = {
            if (bloqueado) TextButton(onClick = alCerrar, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.precios_entendido)) }
            else TextButton(onClick = { alGuardar(texto) }, enabled = !dialogo.enviando, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.precios_guardar))
            }
        },
        dismissButton = {
            if (!bloqueado) TextButton(onClick = alCerrar, enabled = !dialogo.enviando, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.precios_cancelar))
            }
        },
    )
}

@Preview
@Composable
private fun DialogoPreview() {
    GrifoTheme { CambiarPrecioDialogo(DialogoDePrecio(1, "Regular", BigDecimal("17.33"), error = R.string.precios_invalido), false, {}, {}) }
}

@Preview
@Composable
private fun DialogoBloqueadoPreview() {
    GrifoTheme {
        CambiarPrecioDialogo(DialogoDePrecio(1, "Regular", BigDecimal("17.33"), mensajeApi = "Los precios los publica ms-precios"), true, {}, {})
    }
}

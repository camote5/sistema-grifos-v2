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
 * Diálogo de «Cambiar precio» del dueño, en tres pasos según lo que responda ms-precios: escribir el precio y el motivo;
 * confirmar el salto si pasa del máximo configurado; o escribir el precio otra vez si cambia 25 % o más (igual al
 * subir que al bajar). Lo escrito sobrevive al giro de pantalla.
 */
@Composable
fun CambiarPrecioDialogo(
    dialogo: DialogoDePrecio,
    bloqueado: Boolean,
    alGuardar: (String, String, String?) -> Unit,
    alCerrar: () -> Unit,
    alCorregir: () -> Unit = {},
) {
    var texto by rememberSaveable(dialogo.productoId) { mutableStateOf(dialogo.precioActual?.toPlainString().orEmpty()) }
    var motivo by rememberSaveable(dialogo.productoId) { mutableStateOf("") }
    var repetido by rememberSaveable(dialogo.productoId, dialogo.paso) { mutableStateOf("") }
    val enDatos = dialogo.paso == PasoDePrecio.DATOS
    AlertDialog(
        onDismissRequest = { if (!dialogo.enviando) alCerrar() },
        title = { Text(stringResource(R.string.precios_dialogo_titulo, dialogo.producto)) },
        text = {
            Column {
                if (enDatos) {
                    Text(stringResource(R.string.precios_dialogo_ayuda, dialogo.sede), color = TextoSecundario, style = MaterialTheme.typography.bodyMedium)
                }
                if (!bloqueado && enDatos) {
                    OutlinedTextField(
                        value = texto, onValueChange = { texto = it },
                        label = { Text(stringResource(R.string.precios_dialogo_campo)) },
                        singleLine = true, isError = dialogo.error == R.string.precios_invalido,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    )
                    OutlinedTextField(
                        value = motivo, onValueChange = { motivo = it.take(200) },
                        label = { Text(stringResource(R.string.precios_dialogo_motivo)) },
                        supportingText = { Text(stringResource(R.string.precios_dialogo_motivo_ayuda)) },
                        isError = dialogo.error == R.string.precios_motivo_invalido, maxLines = 3,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
                val mensaje = dialogo.mensajeApi ?: dialogo.error?.let { stringResource(it) }
                if (mensaje != null) {
                    // En confirmar o repetir, el mensaje es el salto que calculó ms-precios: es lo que hay que leer.
                    Text(mensaje, color = if (enDatos || dialogo.error != null) Peligro else MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
                }
                if (!bloqueado && dialogo.paso == PasoDePrecio.REPETIR) {
                    OutlinedTextField(
                        value = repetido, onValueChange = { repetido = it },
                        label = { Text(stringResource(R.string.precios_dialogo_repetir)) },
                        singleLine = true, isError = dialogo.error == R.string.precios_no_coinciden,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { alGuardar(texto, motivo, repetido) }),
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    )
                }
            }
        },
        confirmButton = {
            if (bloqueado) TextButton(onClick = alCerrar, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.precios_entendido)) }
            else TextButton(onClick = { alGuardar(texto, motivo, repetido.takeIf { dialogo.paso == PasoDePrecio.REPETIR }) },
                enabled = !dialogo.enviando, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(if (enDatos) R.string.precios_guardar else R.string.precios_confirmar))
            }
        },
        dismissButton = {
            if (!bloqueado) TextButton(onClick = if (enDatos) alCerrar else alCorregir, enabled = !dialogo.enviando,
                modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(if (enDatos) R.string.precios_cancelar else R.string.precios_corregir))
            }
        },
    )
}

@Preview
@Composable
private fun DialogoPreview() {
    GrifoTheme { CambiarPrecioDialogo(DialogoDePrecio(1, "Regular", BigDecimal("17.33"), error = R.string.precios_invalido, sede = "E01"), false, { _, _, _ -> }, {}) }
}

@Preview
@Composable
private fun DialogoBloqueadoPreview() {
    GrifoTheme {
        CambiarPrecioDialogo(DialogoDePrecio(1, "Regular", BigDecimal("17.33"), mensajeApi = "Vas a bajar GASOHOL_REGULAR en E01 de S/ 17.33 a S/ 1.73 (-90.0 %). Es un cambio grande: escribe el precio otra vez para confirmarlo", paso = PasoDePrecio.REPETIR, sede = "E01"), false, { _, _, _ -> }, {})
    }
}

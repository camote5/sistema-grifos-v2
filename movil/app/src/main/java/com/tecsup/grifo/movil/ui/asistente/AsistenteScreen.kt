package com.tecsup.grifo.movil.ui.asistente

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.ui.componentes.CabeceraOscura
import com.tecsup.grifo.movil.ui.theme.Accion
import com.tecsup.grifo.movil.ui.theme.BordeControl
import com.tecsup.grifo.movil.ui.theme.BordeTarjeta
import com.tecsup.grifo.movil.ui.theme.Exito
import com.tecsup.grifo.movil.ui.theme.GrifoTheme
import com.tecsup.grifo.movil.ui.theme.Tarjeta
import com.tecsup.grifo.movil.ui.theme.TextoSecundario
import com.tecsup.grifo.movil.ui.theme.Tinta

/** Pestaña Asistente: chat con la IA local, que responde con los números reales del sistema. */
@Composable
fun AsistenteScreen(viewModel: AsistenteViewModel, perfil: @Composable () -> Unit) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    AsistenteContenido(estado, perfil, viewModel::escribir, viewModel::enviar)
}

/** Sin estado propio: dibuja lo que manda el ViewModel y le avisa de cada evento. */
@Composable
fun AsistenteContenido(estado: AsistenteUiState, perfil: @Composable () -> Unit, alEscribir: (String) -> Unit, alEnviar: (String) -> Unit) {
    val lista = rememberLazyListState()
    LaunchedEffect(estado.mensajes.size, estado.pensando) {
        if (estado.mensajes.isNotEmpty()) lista.animateScrollToItem(estado.mensajes.size)
    }
    val sugerencias = listOf(R.string.asistente_sugerencia_ventas, R.string.asistente_sugerencia_tanques,
        R.string.asistente_sugerencia_merma, R.string.asistente_sugerencia_semana).map { stringResource(it) }
    Column(Modifier.fillMaxSize().imePadding()) {
        CabeceraOscura(stringResource(R.string.seccion_asistente), subtitulo = stringResource(R.string.asistente_subtitulo), acciones = { perfil() })
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = lista, contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Burbuja(Mensaje(false, stringResource(R.string.asistente_bienvenida))) }
            items(estado.mensajes) { Burbuja(it) }
            if (estado.pensando) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.asistente_pensando), color = TextoSecundario, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            sugerencias.forEach { texto ->
                Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(50)).border(1.dp, BordeControl, RoundedCornerShape(50))
                    .background(Tarjeta).let { if (estado.pensando) it else it.clickable { alEnviar(texto) } }.padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center) {
                    Text(texto, color = Tinta, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(estado.pregunta, alEscribir, Modifier.weight(1f).heightIn(min = 52.dp), maxLines = 3,
                shape = RoundedCornerShape(14.dp), label = { Text(stringResource(R.string.asistente_etiqueta)) },
                placeholder = { Text(stringResource(R.string.asistente_pista)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { alEnviar(estado.pregunta) }))
            IconButton(onClick = { alEnviar(estado.pregunta) }, enabled = estado.puedeEnviar, modifier = Modifier.size(52.dp),
                colors = IconButtonDefaults.iconButtonColors(containerColor = Accion, contentColor = Color.White,
                    disabledContainerColor = BordeTarjeta, disabledContentColor = TextoSecundario),
                shape = RoundedCornerShape(14.dp)) {
                Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.asistente_enviar))
            }
        }
    }
}

@Composable
private fun Burbuja(mensaje: Mensaje) {
    val delUsuario = mensaje.deUsuario
    val forma = if (delUsuario) RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp) else RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp)
    Box(Modifier.fillMaxWidth(), contentAlignment = if (delUsuario) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(Modifier.widthIn(max = 320.dp)
            .let { if (delUsuario) it.background(Accion, forma) else it.background(Tarjeta, forma).border(1.dp, BordeTarjeta, forma) }
            .padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(mensaje.texto, color = if (delUsuario) Color.White else Tinta, style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp))
            if (mensaje.verificado) {
                Text(stringResource(R.string.asistente_verificado), color = Exito, style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Preview(showBackground = true, heightDp = 800)
@Composable
private fun VistaPreviaAsistente() {
    GrifoTheme {
        AsistenteContenido(AsistenteUiState(mensajes = listOf(Mensaje(true, "¿Cuánto se vendió hoy?"),
            Mensaje(false, "Hoy se vendió S/ 1,250.50 en 12 ventas (75.80 gal).", verificado = true)), pregunta = "¿Y los tanques?"), {}, {}, {})
    }
}

@Preview(showBackground = true, heightDp = 600)
@Composable
private fun VistaPreviaAsistentePensando() {
    GrifoTheme { AsistenteContenido(AsistenteUiState(mensajes = listOf(Mensaje(true, "¿Hay merma anormal hoy?")), pensando = true), {}, {}, {}) }
}

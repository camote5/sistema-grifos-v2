package com.tecsup.grifo.movil.ui.asistente

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.ui.theme.Azul
import com.tecsup.grifo.movil.ui.theme.Gris
import com.tecsup.grifo.movil.ui.theme.Suave
import com.tecsup.grifo.movil.ui.theme.Verde

/** Pestaña Asistente: chat con la IA local, que responde con los números reales del sistema. */
@Composable
fun AsistenteScreen(viewModel: AsistenteViewModel, alVencerSesion: () -> Unit) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    LaunchedEffect(estado.sesionVencida) { if (estado.sesionVencida) alVencerSesion() }
    ContenidoAsistente(estado, viewModel::escribir, viewModel::enviar)
}

@Composable
private fun ContenidoAsistente(estado: AsistenteUiState, alEscribir: (String) -> Unit, alEnviar: (String) -> Unit) {
    val lista = rememberLazyListState()
    LaunchedEffect(estado.mensajes.size, estado.pensando) {
        if (estado.mensajes.isNotEmpty()) lista.animateScrollToItem(estado.mensajes.size)
    }
    val sugerencias = listOf(R.string.asistente_sugerencia_ventas, R.string.asistente_sugerencia_tanques,
        R.string.asistente_sugerencia_merma, R.string.asistente_sugerencia_semana).map { stringResource(it) }
    Column(Modifier.fillMaxSize().imePadding()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = lista, contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text(stringResource(R.string.seccion_asistente), fontWeight = FontWeight.Bold, fontSize = 26.sp)
                Text(stringResource(R.string.asistente_subtitulo), color = Suave, fontSize = 13.sp)
            }
            item { Burbuja(Mensaje(false, stringResource(R.string.asistente_bienvenida))) }
            items(estado.mensajes) { Burbuja(it) }
            if (estado.pensando) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.padding(4.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.asistente_pensando), color = Suave, fontSize = 13.sp)
                    }
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            sugerencias.forEach { texto ->
                SuggestionChip(onClick = { alEnviar(texto) }, enabled = !estado.pensando, label = { Text(texto, fontSize = 12.sp) })
            }
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(estado.pregunta, alEscribir, Modifier.weight(1f), maxLines = 3,
                placeholder = { Text(stringResource(R.string.asistente_pista)) })
            IconButton(onClick = { alEnviar(estado.pregunta) }, enabled = estado.puedeEnviar) {
                Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.asistente_enviar),
                    tint = if (estado.puedeEnviar) Azul else Suave)
            }
        }
    }
}

@Composable
private fun Burbuja(mensaje: Mensaje) {
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mensaje.deUsuario) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(Modifier.widthIn(max = 300.dp)
            .background(if (mensaje.deUsuario) Azul else Gris, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(mensaje.texto, color = if (mensaje.deUsuario) Color.White else Color.Unspecified, fontSize = 14.sp)
            if (mensaje.verificado) {
                Text(stringResource(R.string.asistente_verificado), color = Verde, fontSize = 11.sp,
                    modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun VistaPreviaAsistente() {
    ContenidoAsistente(AsistenteUiState(mensajes = listOf(Mensaje(true, "¿Cuánto se vendió hoy?"),
        Mensaje(false, "Hoy se vendió S/ 1,250.50 en 12 ventas (75.80 gal).", verificado = true))), {}, {})
}

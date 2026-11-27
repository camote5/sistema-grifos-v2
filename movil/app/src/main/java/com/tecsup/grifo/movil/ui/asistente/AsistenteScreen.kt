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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.tecsup.grifo.movil.datos.remoto.dto.AlertaDto
import com.tecsup.grifo.movil.datos.remoto.dto.PronosticoDto
import com.tecsup.grifo.movil.ui.componentes.ActualizarCada10Segundos
import com.tecsup.grifo.movil.ui.componentes.Formato
import com.tecsup.grifo.movil.ui.theme.Aviso
import com.tecsup.grifo.movil.ui.theme.AvisoBorde
import com.tecsup.grifo.movil.ui.theme.AvisoFondo
import com.tecsup.grifo.movil.ui.theme.Peligro
import com.tecsup.grifo.movil.ui.theme.PeligroSuave
import com.tecsup.grifo.movil.ui.theme.TextoTenue
import java.math.BigDecimal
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
fun AsistenteScreen(viewModel: AsistenteViewModel, alAbrirEmergencia: () -> Unit, perfil: @Composable () -> Unit) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    ActualizarCada10Segundos(viewModel::refrescar)
    AsistenteContenido(estado, perfil, viewModel::escribir, viewModel::enviar, alAbrirEmergencia)
}

/** Sin estado propio: dibuja lo que manda el ViewModel y le avisa de cada evento. */
@Composable
fun AsistenteContenido(estado: AsistenteUiState, perfil: @Composable () -> Unit, alEscribir: (String) -> Unit, alEnviar: (String) -> Unit,
    alAbrirEmergencia: () -> Unit = {}) {
    val lista = rememberLazyListState()
    val hayPanel = estado.precios !is EstadoDePrecios.Cargando
    LaunchedEffect(estado.mensajes.size, estado.pensando) {
        // Antes de los mensajes van el panel de precios (si se dibuja) y la bienvenida.
        if (estado.mensajes.isNotEmpty()) lista.animateScrollToItem(estado.mensajes.size + if (hayPanel) 1 else 0)
    }
    val sugerencias = listOf(R.string.asistente_sugerencia_ventas, R.string.asistente_sugerencia_tanques,
        R.string.asistente_sugerencia_merma, R.string.asistente_sugerencia_semana, R.string.asistente_sugerencia_subida,
        R.string.asistente_sugerencia_alertas, R.string.asistente_sugerencia_precios).map { stringResource(it) }
    Column(Modifier.fillMaxSize().imePadding()) {
        CabeceraOscura(stringResource(R.string.seccion_asistente), subtitulo = stringResource(R.string.asistente_subtitulo), acciones = { perfil() })
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = lista, contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (hayPanel) item { PanelDePrecios(estado.precios, alAbrirEmergencia) }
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

/** Pronóstico de la próxima lista y alertas de precios; sin panorama, una sola línea. */
@Composable
private fun PanelDePrecios(precios: EstadoDePrecios, alAbrirEmergencia: () -> Unit) {
    when (precios) {
        EstadoDePrecios.Cargando -> Unit
        EstadoDePrecios.NoDisponible -> Text(stringResource(R.string.precios_no_disponibles), color = TextoTenue,
            style = MaterialTheme.typography.bodyMedium)
        is EstadoDePrecios.Disponible -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val panorama = precios.panorama
            if (panorama.desactualizado) {
                horaDeLima(panorama.generadoEn)?.let {
                    Text(stringResource(R.string.precios_dato_de, it), color = TextoTenue, style = MaterialTheme.typography.labelMedium)
                }
            }
            panorama.pronostico?.let { TarjetaDePronostico(it) }
            if (panorama.alertas.isNotEmpty()) {
                val cantidad = panorama.alertas.size
                Text(LocalContext.current.resources.getQuantityString(R.plurals.precios_alertas_titulo, cantidad, cantidad),
                    color = Tinta, style = MaterialTheme.typography.titleSmall)
                panorama.alertas.forEach { TarjetaDeAlerta(it, alAbrirEmergencia) }
            }
        }
    }
}

@Composable
private fun TarjetaDePronostico(pronostico: PronosticoDto) {
    val recursos = LocalContext.current.resources
    val forma = RoundedCornerShape(16.dp)
    Column(Modifier.fillMaxWidth().background(Tarjeta, forma).border(1.dp, BordeTarjeta, forma).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tituloDelPronostico(pronostico), color = Tinta, style = MaterialTheme.typography.titleMedium)
        when (val historial = pronostico.historial) {
            is HistorialDelArbol.Suficiente -> Text(
                recursos.getQuantityString(R.plurals.pronostico_acierto, historial.repasadas, historial.aciertos,
                    historial.repasadas, historial.porcentaje.stripTrailingZeros().toPlainString()),
                color = TextoSecundario, style = MaterialTheme.typography.labelLarge)
            HistorialDelArbol.Insuficiente -> Text(stringResource(R.string.pronostico_sin_historial), color = TextoSecundario,
                style = MaterialTheme.typography.labelLarge)
        }
        pronostico.condiciones.forEach { condicion ->
            val veredicto = stringResource(when (condicion.cumple) {
                true -> R.string.pronostico_se_cumple
                false -> R.string.pronostico_no_se_cumple
                null -> R.string.pronostico_sin_dato
            })
            Column {
                Text(condicion.texto.orEmpty(), color = Tinta, style = MaterialTheme.typography.bodyMedium)
                val hoy = condicion.valorHoy?.let { stringResource(R.string.pronostico_condicion_hoy, it) }
                Text(listOfNotNull(hoy, veredicto).joinToString(" · "), color = TextoSecundario, style = MaterialTheme.typography.bodySmall)
            }
        }
        val minimo = pronostico.rangoMin
        val maximo = pronostico.rangoMax
        if (minimo != null && maximo != null) {
            Text(stringResource(R.string.pronostico_rango, pronostico.productoDelRango.orEmpty(), conSigno(minimo), conSigno(maximo)).trim(),
                color = Tinta, style = MaterialTheme.typography.bodyMedium)
        }
        Text(stringResource(R.string.pronostico_nota), color = TextoTenue, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun tituloDelPronostico(p: PronosticoDto): String = p.titulo?.takeIf { it.isNotBlank() } ?: stringResource(when (p.resultado) {
    "SUBIDA_PROBABLE" -> R.string.pronostico_titulo_subida_probable
    "SUBIDA_POSIBLE" -> R.string.pronostico_titulo_subida_posible
    "BAJADA_PROBABLE" -> R.string.pronostico_titulo_bajada_probable
    "BAJADA_POSIBLE" -> R.string.pronostico_titulo_bajada_posible
    "SIN_CAMBIO" -> R.string.pronostico_titulo_sin_cambio
    else -> R.string.pronostico_titulo_no_estimable
})

/** «+ S/ 0.30»: solo el signo y el formato; el monto llega calculado. */
private fun conSigno(monto: BigDecimal): String =
    (if (monto.signum() > 0) "+ " else if (monto.signum() < 0) "− " else "") + Formato.soles(monto.abs())

@Composable
private fun TarjetaDeAlerta(alerta: AlertaDto, alAbrirEmergencia: () -> Unit) {
    val alta = alerta.gravedad.equals("ALTA", ignoreCase = true)
    val etiqueta = stringResource(when {
        alta -> R.string.alerta_etiqueta_alta
        alerta.gravedad.equals("MEDIA", ignoreCase = true) -> R.string.alerta_etiqueta_media
        else -> R.string.alerta_etiqueta_baja
    })
    val hora = horaDeLima(alerta.desde)
    val encabezado = if (hora != null) stringResource(R.string.alerta_etiqueta_con_hora, etiqueta, hora) else etiqueta
    val forma = RoundedCornerShape(16.dp)
    val (fondo, borde, texto) = if (alta) Triple(PeligroSuave, Peligro, Peligro) else Triple(AvisoFondo, AvisoBorde, Aviso)
    Column(Modifier.fillMaxWidth().background(fondo, forma).border(1.dp, borde, forma).padding(14.dp)
        .semantics(mergeDescendants = true) { contentDescription = listOfNotNull(encabezado, alerta.titulo, alerta.detalle).joinToString(". ") },
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(encabezado, color = texto, style = MaterialTheme.typography.labelLarge)
        alerta.titulo?.let { Text(it, color = Tinta, style = MaterialTheme.typography.titleSmall) }
        alerta.detalle?.let { Text(it, color = Tinta, style = MaterialTheme.typography.bodyMedium) }
        if (alerta.requiereIntervencion) {
            Box(Modifier.padding(top = 4.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(50)).border(1.dp, texto, RoundedCornerShape(50))
                .clickable(onClick = alAbrirEmergencia).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.alerta_revisar_emergencia), color = texto, style = MaterialTheme.typography.labelLarge)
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

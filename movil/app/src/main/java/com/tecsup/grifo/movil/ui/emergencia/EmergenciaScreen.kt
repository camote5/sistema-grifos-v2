package com.tecsup.grifo.movil.ui.emergencia

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.ui.componentes.ActualizarCada10Segundos
import com.tecsup.grifo.movil.ui.componentes.AvisoDeDatosViejos
import com.tecsup.grifo.movil.ui.componentes.CabeceraOscura
import com.tecsup.grifo.movil.ui.componentes.EstadoDeCarga
import com.tecsup.grifo.movil.ui.componentes.Formato
import com.tecsup.grifo.movil.ui.componentes.Pastilla
import com.tecsup.grifo.movil.ui.componentes.TarjetaGrifo
import com.tecsup.grifo.movil.ui.componentes.Tono
import com.tecsup.grifo.movil.ui.componentes.textoDeError
import com.tecsup.grifo.movil.ui.theme.AccionSobreSuave
import com.tecsup.grifo.movil.ui.theme.AccionSuave
import com.tecsup.grifo.movil.ui.theme.GrifoTheme
import com.tecsup.grifo.movil.ui.theme.Peligro
import com.tecsup.grifo.movil.ui.theme.PeligroSobreSuave
import com.tecsup.grifo.movil.ui.theme.TextoSecundario
import com.tecsup.grifo.movil.ui.theme.TextoTenue
import com.tecsup.grifo.movil.datos.remoto.dto.ResumenEjecutivoDto
import com.tecsup.grifo.movil.ui.petroia.EspacioDeLaBurbuja

/** Pestaña Emergencia: el estado de cada sede y el bloqueo remoto. El precio de emergencia llega en la M3. */
@Composable
fun EmergenciaScreen(viewModel: EmergenciaViewModel, perfil: @Composable () -> Unit) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    ActualizarCada10Segundos(viewModel::refrescar)
    EmergenciaContenido(estado, perfil, viewModel::actualizar, viewModel::abrirDialogo, viewModel::cerrarDialogo,
        viewModel::confirmar, viewModel::mensajeMostrado)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmergenciaContenido(
    estado: EmergenciaUiState,
    perfil: @Composable () -> Unit,
    alActualizar: () -> Unit,
    alAbrirDialogo: (Int) -> Unit,
    alCerrarDialogo: () -> Unit,
    alConfirmar: (String) -> Unit,
    alMostrarMensaje: () -> Unit,
) {
    val avisos = remember { SnackbarHostState() }
    val mensaje = estado.mensaje?.let { stringResource(it) }
    LaunchedEffect(mensaje) {
        if (mensaje != null) {
            avisos.showSnackbar(mensaje)
            alMostrarMensaje()
        }
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            CabeceraOscura(stringResource(R.string.emergencia_titulo), subtitulo = stringResource(R.string.emergencia_subtitulo),
                acciones = { perfil() })
            val sinDatos = estado.resumen == null
            EstadoDeCarga(
                cargando = sinDatos && estado.cargando,
                error = if (sinDatos && estado.error != null) textoDeError(estado.error) else null,
                vacio = if (estado.mostrarVacio) R.string.emergencia_vacio else null,
                alReintentar = alActualizar,
            ) {
                PullToRefreshBox(isRefreshing = estado.actualizando, onRefresh = alActualizar, modifier = Modifier.fillMaxSize()) {
                    Cuerpo(estado, alActualizar, alAbrirDialogo)
                }
            }
        }
        SnackbarHost(avisos, Modifier.align(Alignment.BottomCenter).padding(bottom = EspacioDeLaBurbuja))
    }
    estado.dialogo?.let { DialogoDeBloqueo(it, alCerrarDialogo, alConfirmar) }
}

@Composable
private fun Cuerpo(estado: EmergenciaUiState, alReintentar: () -> Unit, alAbrirDialogo: (Int) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = EspacioDeLaBurbuja), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (estado.datosDesactualizados) item { AvisoDeDatosViejos(Formato.hora(estado.resumen?.actualizadoEn), alReintentar) }
        item { Text(stringResource(R.string.emergencia_sedes), style = MaterialTheme.typography.titleMedium) }
        items(estado.sedes.size) { i -> TarjetaDeEmergencia(estado.sedes[i]) { alAbrirDialogo(estado.sedes[i].id) } }
        item { Protocolo() }
    }
}

@Composable
private fun TarjetaDeEmergencia(sede: SedeEmergencia, alTocar: () -> Unit) {
    TarjetaGrifo(Modifier.fillMaxWidth(), borde = if (sede.bloqueada) Peligro else com.tecsup.grifo.movil.ui.theme.BordeTarjeta,
        anchoBorde = if (sede.bloqueada) 2 else 1) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(sede.nombre, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (sede.bloqueada) Pastilla(stringResource(R.string.emergencia_bloqueada_sin_motivo), Tono.PELIGRO, conPunto = true)
            else Pastilla(stringResource(R.string.emergencia_operando), Tono.EXITO, conPunto = true)
        }
        if (sede.bloqueada) {
            Text(sede.motivo?.let { stringResource(R.string.emergencia_bloqueada_motivo, it) } ?: stringResource(R.string.emergencia_bloqueada_sin_motivo),
                color = PeligroSobreSuave, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
            val etiqueta = stringResource(R.string.emergencia_desbloquear_de, sede.codigo)
            OutlinedButton(onClick = alTocar, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 10.dp)
                .semantics { contentDescription = etiqueta }) {
                Text(stringResource(R.string.emergencia_desbloquear), color = com.tecsup.grifo.movil.ui.theme.Tinta, fontWeight = FontWeight.Bold)
            }
        } else {
            val etiqueta = stringResource(R.string.emergencia_bloquear_de, sede.codigo)
            Button(onClick = alTocar, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 10.dp)
                .semantics { contentDescription = etiqueta },
                colors = ButtonDefaults.buttonColors(containerColor = Peligro)) {
                Text(stringResource(R.string.emergencia_bloquear), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun Protocolo() {
    val pasos = listOf(
        R.string.emergencia_paso_1_titulo to R.string.emergencia_paso_1, R.string.emergencia_paso_2_titulo to R.string.emergencia_paso_2,
        R.string.emergencia_paso_3_titulo to R.string.emergencia_paso_3, R.string.emergencia_paso_4_titulo to R.string.emergencia_paso_4,
    )
    TarjetaGrifo(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.emergencia_protocolo), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            pasos.forEachIndexed { i, (titulo, detalle) ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                    Box(Modifier.size(28.dp).clip(CircleShape).background(AccionSuave), contentAlignment = Alignment.Center) {
                        Text("${i + 1}", color = AccionSobreSuave, style = MaterialTheme.typography.labelLarge)
                    }
                    Text(buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(stringResource(titulo)) }
                        append(" ")
                        append(stringResource(detalle))
                    }, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun DialogoDeBloqueo(dialogo: DialogoBloqueo, alCerrar: () -> Unit, alConfirmar: (String) -> Unit) {
    var motivo by rememberSaveable(dialogo.estacionId) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = alCerrar,
        title = {
            Text(stringResource(if (dialogo.bloquear) R.string.emergencia_dialogo_bloquear else R.string.emergencia_dialogo_desbloquear, dialogo.codigo))
        },
        text = {
            Column {
                Text(if (dialogo.bloquear) stringResource(R.string.emergencia_consecuencia_bloquear)
                    else stringResource(R.string.emergencia_consecuencia_desbloquear, dialogo.nombre),
                    color = TextoSecundario, style = MaterialTheme.typography.bodyMedium)
                if (dialogo.bloquear) {
                    OutlinedTextField(motivo, { motivo = it }, label = { Text(stringResource(R.string.emergencia_motivo)) },
                        supportingText = { Text(stringResource(R.string.emergencia_motivo_ayuda)) },
                        isError = dialogo.error != null, minLines = 2, maxLines = 4,
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
                }
                val mensaje = dialogo.mensajeApi ?: dialogo.error?.let { stringResource(it) }
                if (mensaje != null) Text(mensaje, color = Peligro, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = { alConfirmar(motivo) }, enabled = !dialogo.enviando, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(if (dialogo.bloquear) R.string.emergencia_confirmar_bloquear else R.string.emergencia_confirmar_desbloquear),
                    color = if (dialogo.bloquear) Peligro else com.tecsup.grifo.movil.ui.theme.Tinta, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = alCerrar, enabled = !dialogo.enviando, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.emergencia_cancelar))
            }
        },
    )
}

private fun ejemplo(): EmergenciaUiState {
    val e1 = com.tecsup.grifo.movil.datos.remoto.dto.EstacionEnVivoDto(
        1, "E01", "E01 Principal", false, null,
        com.tecsup.grifo.movil.datos.remoto.dto.HoyDto(180, java.math.BigDecimal("9420.00"), java.math.BigDecimal("512.4"), emptyMap(), null, null, null),
        emptyList(), emptyList(), 0, emptyList(), emptyList(),
        com.tecsup.grifo.movil.datos.remoto.dto.ComprobantesEnVivoDto(0, 0), emptyList(), "2026-11-25T16:40:00-05:00")
    val e2 = e1.copy(estacionId = 2, codigo = "E02", nombre = "E02 Norte", bloqueada = true, bloqueoMotivo = "Fuga en tanque 2")
    return EmergenciaUiState(cargando = false, resumen = ResumenEjecutivoDto("2026-11-25", 2, 1, 7, 8, 287, java.math.BigDecimal("16240.00"),
        java.math.BigDecimal("912.0"), emptyMap(), null, null, 0, listOf(e1, e2), "2026-11-25T16:40:00-05:00"))
}

@Preview(showBackground = true, heightDp = 1000)
@Composable
private fun EmergenciaPreview() {
    GrifoTheme { EmergenciaContenido(ejemplo(), {}, {}, {}, {}, {}, {}) }
}

@Preview(showBackground = true, heightDp = 800)
@Composable
private fun EmergenciaDialogoPreview() {
    GrifoTheme {
        EmergenciaContenido(ejemplo().copy(dialogo = DialogoBloqueo(1, "E01", "E01 Principal", bloquear = true, error = R.string.emergencia_motivo_obligatorio)),
            {}, {}, {}, {}, {}, {})
    }
}

@Preview(showBackground = true)
@Composable
private fun EmergenciaErrorPreview() {
    GrifoTheme { EmergenciaContenido(EmergenciaUiState(cargando = false, error = ErrorCarga.SIN_CONEXION), {}, {}, {}, {}, {}, {}) }
}

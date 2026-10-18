package com.tecsup.grifo.movil.ui.despachos

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.PuestoTrabajo
import com.tecsup.grifo.movil.datos.remoto.DespachoDto
import com.tecsup.grifo.movil.datos.remoto.MangueraDto
import com.tecsup.grifo.movil.ui.componentes.PantallaDeSeccion
import com.tecsup.grifo.movil.ui.theme.GrifoTheme
import java.math.BigDecimal

/** Sección Despachos: registrar un despacho en el surtidor del playero y ver los de hoy (GRIFO-38). */
@Composable
fun DespachosScreen(viewModel: DespachosViewModel, alElegirPuesto: () -> Unit, alVencerSesion: () -> Unit) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.cargar()
        onPauseOrDispose { }
    }
    LaunchedEffect(estado.error) {
        if (estado.error == ErrorCarga.SESION_VENCIDA) alVencerSesion()
    }
    DespachosContenido(estado, viewModel::elegirManguera, viewModel::cambiarGalones, viewModel::registrar, alElegirPuesto)
}

@Composable
fun DespachosContenido(
    estado: DespachosUiState,
    alElegirManguera: (Int) -> Unit,
    alCambiarGalones: (String) -> Unit,
    alRegistrar: () -> Unit,
    alElegirPuesto: () -> Unit,
) {
    val foco = LocalFocusManager.current
    PantallaDeSeccion(stringResource(R.string.seccion_despachos)) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val puesto = estado.puesto
            when {
                estado.cargando -> CircularProgressIndicator()
                puesto == null -> {
                    Text(stringResource(R.string.despachos_sin_puesto))
                    Button(onClick = alElegirPuesto) { Text(stringResource(R.string.turno_elegir)) }
                }
                else -> {
                    Text(stringResource(R.string.despachos_puesto, puesto.islaCodigo, puesto.surtidorCodigo),
                        style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.despachos_manguera), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        estado.mangueras.forEach { m ->
                            FilterChip(
                                selected = m.id == estado.mangueraElegida,
                                onClick = { alElegirManguera(m.id) },
                                label = { Text(stringResource(R.string.despachos_chip, m.numero, m.productoNombre)) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = estado.galonesTexto,
                        onValueChange = alCambiarGalones,
                        label = { Text(stringResource(R.string.despachos_galones)) },
                        isError = estado.galonesInvalidos,
                        supportingText = if (estado.galonesInvalidos) {
                            { Text(stringResource(R.string.despachos_galones_invalidos)) }
                        } else null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { foco.clearFocus(); alRegistrar() },
                        enabled = estado.puedeRegistrar,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (estado.enviando) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Text(stringResource(if (estado.uuidPendiente != null) R.string.reintentar else R.string.despachos_registrar))
                        }
                    }
                    estado.confirmacion?.let { Confirmacion(it) }
                    estado.mensajeApi?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    when (estado.error) {
                        ErrorCarga.SIN_CONEXION -> Text(stringResource(R.string.despachos_sin_conexion), color = MaterialTheme.colorScheme.error)
                        ErrorCarga.DESCONOCIDO -> Text(stringResource(R.string.error_desconocido), color = MaterialTheme.colorScheme.error)
                        else -> Unit
                    }
                    DeHoy(estado.deHoy)
                }
            }
        }
    }
}

@Composable
private fun Confirmacion(d: DespachoDto) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.despachos_registrado), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.despachos_detalle, galones(d.galones), d.producto, soles(d.precioUnitario)))
            Text(stringResource(R.string.despachos_monto, soles(d.monto)), style = MaterialTheme.typography.headlineSmall)
        }
    }
}

@Composable
private fun DeHoy(lista: List<DespachoDto>) {
    Text(stringResource(R.string.despachos_de_hoy), style = MaterialTheme.typography.titleMedium)
    if (lista.isEmpty()) {
        Text(stringResource(R.string.despachos_vacio), style = MaterialTheme.typography.bodyMedium)
        return
    }
    lista.forEach { d ->
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${d.fechaHora.substring(11, 16)} · M${d.mangueraNumero} · ${galones(d.galones)} gal")
            Text("S/ ${soles(d.monto)}")
        }
        HorizontalDivider()
    }
}

private fun galones(valor: BigDecimal) = valor.stripTrailingZeros().toPlainString()

private fun soles(valor: BigDecimal) = valor.setScale(2).toPlainString()

@Preview(showBackground = true)
@Composable
private fun DespachosPreview() {
    val mangueras = listOf(
        MangueraDto(1, 1, true, 1, "TQ-G90", 1, "G90", "Gasohol 90"),
        MangueraDto(2, 2, true, 2, "TQ-DB5", 2, "DB5", "Diésel B5"),
    )
    val registrado = DespachoDto(7, "u", 1, 1, "S1", "Gasohol 90", "2026-10-18T09:15:00-05:00",
        BigDecimal("10.5"), BigDecimal("17.00"), BigDecimal("178.50"))
    GrifoTheme {
        DespachosContenido(
            DespachosUiState(cargando = false, puesto = PuestoTrabajo(1, "I1", "Isla 1", 3, "S1"), mangueras = mangueras,
                mangueraElegida = 1, confirmacion = registrado, deHoy = listOf(registrado)),
            {}, {}, {}, {},
        )
    }
}

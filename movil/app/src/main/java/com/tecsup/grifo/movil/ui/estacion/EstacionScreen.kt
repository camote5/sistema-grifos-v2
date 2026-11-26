package com.tecsup.grifo.movil.ui.estacion

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.remoto.dto.EstacionEnVivoDto
import com.tecsup.grifo.movil.datos.remoto.dto.TanqueEnVivoDto
import com.tecsup.grifo.movil.ui.componentes.ActualizarCada10Segundos
import com.tecsup.grifo.movil.ui.componentes.AvisoDeDatosViejos
import com.tecsup.grifo.movil.ui.componentes.BarraDeNivel
import com.tecsup.grifo.movil.ui.componentes.CabeceraOscura
import com.tecsup.grifo.movil.ui.componentes.EstadoDeCarga
import com.tecsup.grifo.movil.ui.componentes.FilaDeVenta
import com.tecsup.grifo.movil.ui.componentes.Formato
import com.tecsup.grifo.movil.ui.componentes.Pastilla
import com.tecsup.grifo.movil.ui.componentes.TarjetaGrifo
import com.tecsup.grifo.movil.ui.componentes.Tono
import com.tecsup.grifo.movil.ui.componentes.textoDeError
import com.tecsup.grifo.movil.ui.theme.BordeTarjeta
import com.tecsup.grifo.movil.ui.theme.CifraGrande
import com.tecsup.grifo.movil.ui.theme.ColoresCombustible
import com.tecsup.grifo.movil.ui.theme.Divisor
import com.tecsup.grifo.movil.ui.theme.Exito
import com.tecsup.grifo.movil.ui.theme.GrifoTheme
import com.tecsup.grifo.movil.ui.theme.Peligro
import com.tecsup.grifo.movil.ui.theme.PeligroSobreSuave
import com.tecsup.grifo.movil.ui.theme.PeligroSuave
import com.tecsup.grifo.movil.ui.theme.TextoTenue
import com.tecsup.grifo.movil.ui.theme.Tinta
import java.math.BigDecimal

/** Monitor de una estación: niveles, islas y ventas en vivo. Se abre desde Inicio. */
@Composable
fun EstacionScreen(viewModel: EstacionViewModel, alVolver: () -> Unit, alAbrirEmergencia: () -> Unit) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    ActualizarCada10Segundos(viewModel::refrescar)
    EstacionContenido(estado, alVolver, alAbrirEmergencia, viewModel::refrescar)
}

@Composable
fun EstacionContenido(estado: EstacionUiState, alVolver: () -> Unit, alAbrirEmergencia: () -> Unit, alReintentar: () -> Unit) {
    val e = estado.datos
    Column(Modifier.fillMaxSize()) {
        CabeceraOscura(
            titulo = e?.nombre ?: stringResource(R.string.estacion_titulo), subtitulo = e?.codigo, alVolver = alVolver,
            extra = e?.let { { EstadoDeLaSede(it) } },
        )
        EstadoDeCarga(
            cargando = e == null && estado.cargando,
            error = if (e == null && estado.error != null) textoDeError(estado.error) else null,
            vacio = null, alReintentar = alReintentar,
        ) {
            if (e != null) Monitor(e, estado.datosDesactualizados, alAbrirEmergencia, alReintentar)
        }
    }
}

@Composable
private fun EstadoDeLaSede(e: EstacionEnVivoDto) {
    val activas = e.islas.count { it.activa && it.surtidoresOperativos > 0 }
    if (e.bloqueada) Pastilla(stringResource(R.string.sede_bloqueada), Tono.PELIGRO, conPunto = true)
    else Pastilla(if (activas == e.islas.size) stringResource(R.string.estacion_todas_activas)
        else stringResource(R.string.sede_islas_activas, activas, e.islas.size), Tono.EXITO, conPunto = true)
}

@Composable
private fun Monitor(e: EstacionEnVivoDto, desactualizado: Boolean, alAbrirEmergencia: () -> Unit, alReintentar: () -> Unit) {
    val productos = e.tanques.map { it.producto }.distinct().sorted()
    val activas = e.islas.count { it.activa && it.surtidoresOperativos > 0 }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (desactualizado) item { AvisoDeDatosViejos(Formato.hora(e.actualizadoEn), alReintentar) }
        if (e.bloqueada) item {
            TarjetaGrifo(Modifier.fillMaxWidth(), fondo = PeligroSuave, borde = Peligro) {
                Text(stringResource(R.string.estacion_bloqueada_titulo), color = PeligroSobreSuave, style = MaterialTheme.typography.titleSmall)
                Text(e.bloqueoMotivo?.let { stringResource(R.string.emergencia_bloqueada_motivo, it) } ?: stringResource(R.string.emergencia_bloqueada_sin_motivo),
                    color = PeligroSobreSuave, style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = alAbrirEmergencia, modifier = Modifier.heightIn(min = 48.dp).padding(top = 8.dp)) {
                    Text(stringResource(R.string.estacion_ir_a_emergencia), color = Tinta, fontWeight = FontWeight.Bold)
                }
            }
        }
        item {
            val criticos = e.tanques.count { it.nivel == "CRITICO" }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.estacion_niveles), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (criticos > 0) Text(androidx.compose.ui.res.pluralStringResource(R.plurals.estacion_criticos, criticos, criticos), color = Peligro, style = MaterialTheme.typography.labelLarge)
            }
        }
        items(e.tanques.chunked(2)) { fila ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                fila.forEach { NivelDeTanque(it, productos.indexOf(it.producto), Modifier.weight(1f)) }
                if (fila.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.estacion_islas), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(stringResource(R.string.estacion_islas_activas, activas, e.islas.size), color = com.tecsup.grifo.movil.ui.theme.Accion,
                    style = MaterialTheme.typography.labelLarge)
            }
        }
        items(e.islas.chunked(2)) { fila ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                fila.forEach { isla ->
                    TarjetaGrifo(Modifier.weight(1f)) {
                        Text(stringResource(R.string.venta_isla, isla.codigo) + (isla.operadores.firstOrNull()?.let { " · $it" } ?: ""),
                            style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        Text(Formato.soles(isla.total), style = CifraGrande)
                        val atendiendo = isla.operadores.isNotEmpty()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Spacer(Modifier.size(8.dp).clip(CircleShape).background(if (atendiendo) Exito else TextoTenue))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(if (atendiendo) R.string.estacion_atendiendo else R.string.estacion_sin_operador),
                                color = TextoTenue, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (fila.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.estacion_ventas_en_vivo), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Pastilla(stringResource(R.string.estacion_en_vivo), Tono.EXITO, conPunto = true)
            }
        }
        item {
            TarjetaGrifo(Modifier.fillMaxWidth()) {
                if (e.ultimasVentas.isEmpty()) Text(stringResource(R.string.ventas_vacio), color = TextoTenue)
                val nombres = e.ultimasVentas.mapNotNull { it.productos }.distinct().sorted()
                e.ultimasVentas.forEachIndexed { i, venta ->
                    if (i > 0) HorizontalDivider(color = Divisor)
                    FilaDeVenta(null, venta, nombres.indexOf(venta.productos))
                }
            }
            Text(stringResource(R.string.estacion_sincronizacion, Formato.fechaHora(e.actualizadoEn)), color = TextoTenue,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun NivelDeTanque(tanque: TanqueEnVivoDto, indiceColor: Int, modifier: Modifier) {
    val color = ColoresCombustible[indiceColor.coerceAtLeast(0) % ColoresCombustible.size]
    val critico = tanque.nivel == "CRITICO"
    TarjetaGrifo(modifier, borde = if (critico) Peligro else BordeTarjeta, anchoBorde = if (critico) 2 else 1) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.size(8.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(6.dp))
            Text(tanque.producto, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1)
            Text(Formato.porcentaje(tanque.porcentaje), color = if (critico) Peligro else TextoTenue, style = MaterialTheme.typography.labelLarge)
        }
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 4.dp)) {
            Text(Formato.galonesEnteros(tanque.stockGal), style = CifraGrande)
            Text(" " + Formato.unidad(tanque.unidad), color = TextoTenue, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 3.dp))
        }
        BarraDeNivel(tanque.porcentaje.toFloat() / 100f, color, Modifier.padding(vertical = 6.dp))
        Text(if (critico) stringResource(R.string.estacion_stock_critico)
            else stringResource(R.string.estacion_capacidad, Formato.galonesEnteros(tanque.capacidadGal), Formato.unidad(tanque.unidad)),
            color = if (critico) Peligro else TextoTenue, style = MaterialTheme.typography.bodySmall)
    }
}

private fun ejemplo(bloqueada: Boolean = false) = EstacionEnVivoDto(
    1, "E01", "E01 Principal", bloqueada, if (bloqueada) "Fuga en tanque 2" else null,
    com.tecsup.grifo.movil.datos.remoto.dto.HoyDto(180, BigDecimal("9420.00"), BigDecimal("512.4"), emptyMap(), null, null, null),
    listOf(com.tecsup.grifo.movil.datos.remoto.dto.IslaEnVivoDto(1, "I1", "Isla 1", true, 4, 4, listOf("Juan Isla"), BigDecimal("3200.00"), BigDecimal("180.0")),
        com.tecsup.grifo.movil.datos.remoto.dto.IslaEnVivoDto(2, "I2", "Isla 2", true, 4, 3, emptyList(), BigDecimal("1500.00"), BigDecimal("90.0"))),
    emptyList(), 0,
    listOf(TanqueEnVivoDto(1, "T1", "Regular", BigDecimal("3600"), BigDecimal("5000"), BigDecimal("72.0"), "NORMAL"),
        TanqueEnVivoDto(2, "T2", "Diésel B5", BigDecimal("400"), BigDecimal("5000"), BigDecimal("8.0"), "CRITICO")),
    listOf(com.tecsup.grifo.movil.datos.remoto.dto.VentaRecienteDto(1, "2026-11-25T16:38:10-05:00", "I1", "Juan Isla", "Regular", BigDecimal("8.0"),
        BigDecimal("138.64"), "EFECTIVO", "B001-1", "ACEPTADO", "COMPLETADA")),
    com.tecsup.grifo.movil.datos.remoto.dto.ComprobantesEnVivoDto(0, 0), emptyList(), "2026-11-25T16:40:00-05:00")

@Preview(showBackground = true, heightDp = 1000)
@Composable
private fun EstacionPreview() {
    GrifoTheme { EstacionContenido(EstacionUiState(cargando = false, datos = ejemplo()), {}, {}, {}) }
}

@Preview(showBackground = true, heightDp = 1000)
@Composable
private fun EstacionBloqueadaPreview() {
    GrifoTheme { EstacionContenido(EstacionUiState(cargando = false, datos = ejemplo(true), error = ErrorCarga.SIN_CONEXION), {}, {}, {}) }
}

@Preview(showBackground = true)
@Composable
private fun EstacionErrorPreview() {
    GrifoTheme { EstacionContenido(EstacionUiState(cargando = false, error = ErrorCarga.SIN_CONEXION), {}, {}, {}) }
}

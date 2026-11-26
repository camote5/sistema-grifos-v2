package com.tecsup.grifo.movil.ui.ventas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.ui.componentes.ActualizarCada10Segundos
import com.tecsup.grifo.movil.ui.componentes.AvisoDeDatosViejos
import com.tecsup.grifo.movil.ui.componentes.CabeceraOscura
import com.tecsup.grifo.movil.ui.componentes.EstadoDeCarga
import com.tecsup.grifo.movil.ui.componentes.FilaDeBarra
import com.tecsup.grifo.movil.ui.componentes.FilaDeVenta
import com.tecsup.grifo.movil.ui.componentes.Formato
import com.tecsup.grifo.movil.ui.componentes.GraficoApilado
import com.tecsup.grifo.movil.ui.componentes.GraficoDeBarras
import com.tecsup.grifo.movil.ui.componentes.SelectorSegmentado
import com.tecsup.grifo.movil.ui.componentes.TarjetaGrifo
import com.tecsup.grifo.movil.ui.componentes.TramoApilado
import com.tecsup.grifo.movil.ui.componentes.Variacion
import com.tecsup.grifo.movil.ui.componentes.textoDeError
import com.tecsup.grifo.movil.ui.theme.Accion
import com.tecsup.grifo.movil.ui.theme.Divisor
import com.tecsup.grifo.movil.ui.theme.GrifoTheme
import com.tecsup.grifo.movil.ui.theme.TextoSecundario
import com.tecsup.grifo.movil.ui.theme.TextoTenue
import com.tecsup.grifo.movil.ui.theme.Tinta
import java.math.BigDecimal

private val COLORES_DE_MEDIO = mapOf(
    "EFECTIVO" to Tinta, "TARJETA" to Accion, "BILLETERA" to Color(0xFF0F766E), "CREDITO" to Color(0xFFC2410C), "MIXTO" to Color(0xFF7E22CE),
)

/** Pestaña Ventas: las ventas de hoy. Los períodos (semana, mes) llegan en la M2: aquí no hay selector de período. */
@Composable
fun VentasScreen(viewModel: VentasViewModel, perfil: @Composable () -> Unit) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    ActualizarCada10Segundos(viewModel::refrescar)
    VentasContenido(estado, viewModel::elegirSede, viewModel::actualizar, perfil)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VentasContenido(estado: VentasUiState, alElegirSede: (Int?) -> Unit, alActualizar: () -> Unit, perfil: @Composable () -> Unit) {
    val sedes = estado.sedes
    val opciones = listOf(stringResource(R.string.inicio_sede_todas)) + sedes.map { it.codigo }
    Column(Modifier.fillMaxSize()) {
        CabeceraOscura(
            titulo = stringResource(R.string.ventas_titulo),
            acciones = { perfil() },
            extra = if (sedes.isEmpty()) null else {
                { SelectorSegmentado(opciones, sedes.indexOfFirst { it.id == estado.sedeId } + 1, { alElegirSede(sedes.getOrNull(it - 1)?.id) }) }
            },
        )
        val sinDatos = estado.resumen == null
        EstadoDeCarga(
            cargando = sinDatos && estado.cargando,
            error = if (sinDatos && estado.error != null) textoDeError(estado.error) else null,
            vacio = if (estado.sinVentas) R.string.ventas_vacio else null,
            alReintentar = alActualizar,
        ) {
            PullToRefreshBox(isRefreshing = estado.actualizando, onRefresh = alActualizar, modifier = Modifier.fillMaxSize()) {
                Cuerpo(estado, alActualizar)
            }
        }
    }
}

@Composable
private fun Cuerpo(estado: VentasUiState, alReintentar: () -> Unit) {
    val indicadores = estado.indicadores ?: return
    val recursos = LocalContext.current.resources
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (estado.datosDesactualizados) item { AvisoDeDatosViejos(Formato.hora(estado.resumen?.actualizadoEn), alReintentar) }
        item {
            TarjetaGrifo(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ventas_total_etiqueta), color = TextoTenue, style = MaterialTheme.typography.labelMedium)
                Text(Formato.soles(indicadores.total), fontSize = 30.sp, fontWeight = FontWeight.ExtraBold,
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 30.sp, lineHeight = 36.sp), modifier = Modifier.padding(top = 4.dp))
                if (indicadores.variacion != null) Variacion(indicadores.variacion, stringResource(R.string.indicador_vs_ayer))
                else Text(stringResource(R.string.indicador_sin_dato_ayer), color = TextoSecundario, style = MaterialTheme.typography.labelMedium)
                Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Dato(stringResource(R.string.indicador_volumen), Formato.volumenes(indicadores.volumenes, indicadores.galones))
                    Dato(stringResource(R.string.indicador_comprobantes), indicadores.comprobantes.toString())
                }
            }
        }
        item {
            TarjetaGrifo(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ventas_por_sede), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 12.dp))
                val filas = estado.barrasPorSede.mapIndexed { i, b ->
                    FilaDeBarra(b.nombre, Formato.soles(b.total), b.proporcion, if (i == 0) Accion else TextoSecundario)
                }
                GraficoDeBarras(filas, stringResource(R.string.ventas_por_sede_descripcion,
                    estado.barrasPorSede.joinToString("; ") { "${it.nombre} ${Formato.soles(it.total)}" }))
            }
        }
        if (estado.mediosDePago.isNotEmpty()) item {
            TarjetaGrifo(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ventas_por_medio), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 10.dp))
                val medios = estado.mediosDePago
                val leyenda = medios.map { recursos.getString(R.string.ventas_medio_leyenda, Formato.medioDePago(it.medio), it.porcentaje) }
                GraficoApilado(medios.map { TramoApilado(it.proporcion, COLORES_DE_MEDIO[it.medio] ?: TextoSecundario) },
                    stringResource(R.string.ventas_por_medio_descripcion, leyenda.joinToString(", ")))
                Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    medios.forEachIndexed { i, m ->
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(COLORES_DE_MEDIO[m.medio] ?: TextoSecundario))
                            Text(leyenda[i], Modifier.padding(start = 8.dp).weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Text(Formato.soles(m.monto), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
        item {
            TarjetaGrifo(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ventas_ultimas), style = MaterialTheme.typography.titleMedium)
                val ventas = estado.ultimasVentas.take(10)
                if (ventas.isEmpty()) Text(stringResource(R.string.ventas_ultimas_vacio), color = TextoSecundario, modifier = Modifier.padding(top = 8.dp))
                val nombres = ventas.mapNotNull { it.second.productos }.distinct().sorted()
                ventas.forEachIndexed { i, (sede, venta) ->
                    if (i > 0) HorizontalDivider(color = Divisor)
                    FilaDeVenta(sede, venta, nombres.indexOf(venta.productos))
                }
            }
        }
    }
}

@Composable
private fun Dato(etiqueta: String, valor: String) {
    Column {
        Text(etiqueta, color = TextoTenue, style = MaterialTheme.typography.labelSmall)
        Text(valor, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold), modifier = Modifier.padding(top = 2.dp))
    }
}

private fun ejemplo(): VentasUiState {
    val e1 = com.tecsup.grifo.movil.datos.remoto.dto.EstacionEnVivoDto(
        1, "E01", "E01 Principal", false, null,
        com.tecsup.grifo.movil.datos.remoto.dto.HoyDto(180, BigDecimal("9420.00"), BigDecimal("512.4"),
            mapOf("EFECTIVO" to BigDecimal("5000.00"), "TARJETA" to BigDecimal("3000.00"), "BILLETERA" to BigDecimal("1420.00")), BigDecimal("8990.00"),
            BigDecimal("4.8"), "2026-11-25T16:40:00-05:00", listOf(com.tecsup.grifo.movil.datos.remoto.dto.VolumenDto("GAL", BigDecimal("512.40")))),
        emptyList(), emptyList(), 0, emptyList(),
        listOf(com.tecsup.grifo.movil.datos.remoto.dto.VentaRecienteDto(1, "2026-11-25T16:38:10-05:00", "I1", "Juan Isla", "Regular", BigDecimal("8.0"),
            BigDecimal("138.64"), "EFECTIVO", "B001-1", "ACEPTADO", "COMPLETADA"),
            com.tecsup.grifo.movil.datos.remoto.dto.VentaRecienteDto(2, "2026-11-25T16:35:02-05:00", "I2", "Ana Pista", "Diésel B5", BigDecimal("12.0"),
                BigDecimal("261.72"), "TARJETA", "B001-2", "ACEPTADO", "COMPLETADA")),
        com.tecsup.grifo.movil.datos.remoto.dto.ComprobantesEnVivoDto(0, 0), emptyList(), "2026-11-25T16:40:00-05:00")
    val e2 = e1.copy(estacionId = 2, codigo = "E02", nombre = "E02 Norte", hoy = e1.hoy.copy(total = BigDecimal("6820.00")), ultimasVentas = emptyList())
    val resumen = com.tecsup.grifo.movil.datos.remoto.dto.ResumenEjecutivoDto(
        "2026-11-25", 2, 0, 7, 8, 287, BigDecimal("16240.00"), BigDecimal("912.0"),
        mapOf("EFECTIVO" to BigDecimal("8500.00"), "TARJETA" to BigDecimal("4400.00"), "BILLETERA" to BigDecimal("2340.00"), "CREDITO" to BigDecimal("1000.00")),
        BigDecimal("15500.00"), BigDecimal("4.8"), 0, listOf(e1, e2), "2026-11-25T16:40:00-05:00",
        listOf(com.tecsup.grifo.movil.datos.remoto.dto.VolumenDto("GAL", BigDecimal("912.00"))))
    return VentasUiState(cargando = false, resumen = resumen)
}

@Preview(showBackground = true, heightDp = 1300)
@Composable
private fun VentasPreview() {
    GrifoTheme { VentasContenido(ejemplo(), {}, {}, {}) }
}

@Preview(showBackground = true)
@Composable
private fun VentasVaciasPreview() {
    GrifoTheme { VentasContenido(ejemplo().let { it.copy(resumen = it.resumen!!.copy(ventas = 0, detalle = it.resumen!!.detalle.map { e -> e.copy(hoy = e.hoy.copy(ventas = 0)) })) }, {}, {}, {}) }
}

@Preview(showBackground = true)
@Composable
private fun VentasErrorPreview() {
    GrifoTheme { VentasContenido(VentasUiState(cargando = false, error = ErrorCarga.SIN_CONEXION), {}, {}, {}) }
}

package com.tecsup.grifo.movil.ui.auditoria

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.remoto.dto.ComprobantesEnVivoDto
import com.tecsup.grifo.movil.datos.remoto.dto.EstacionEnVivoDto
import com.tecsup.grifo.movil.datos.remoto.dto.HoyDto
import com.tecsup.grifo.movil.datos.remoto.dto.ResumenEjecutivoDto
import com.tecsup.grifo.movil.datos.remoto.dto.VentaRecienteDto
import com.tecsup.grifo.movil.ui.componentes.ActualizarCada10Segundos
import com.tecsup.grifo.movil.ui.componentes.AvisoDeDatosViejos
import com.tecsup.grifo.movil.ui.componentes.CabeceraOscura
import com.tecsup.grifo.movil.ui.componentes.EstadoDeCarga
import com.tecsup.grifo.movil.ui.componentes.FilaDeVenta
import com.tecsup.grifo.movil.ui.componentes.Formato
import com.tecsup.grifo.movil.ui.componentes.TarjetaGrifo
import com.tecsup.grifo.movil.ui.componentes.textoDeError
import com.tecsup.grifo.movil.ui.theme.Divisor
import com.tecsup.grifo.movil.ui.theme.GrifoTheme
import com.tecsup.grifo.movil.ui.petroia.EspacioDeLaBurbuja
import java.math.BigDecimal

/** Auditoría: las últimas ventas de cada estación, en vivo. */
@Composable
fun AuditoriaScreen(viewModel: AuditoriaViewModel, alVolver: () -> Unit) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    ActualizarCada10Segundos(viewModel::refrescar)
    AuditoriaContenido(estado, alVolver, viewModel::actualizar)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuditoriaContenido(estado: AuditoriaUiState, alVolver: () -> Unit, alActualizar: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        CabeceraOscura(stringResource(R.string.auditoria_titulo), alVolver = alVolver)
        val sinDatos = estado.resumen == null
        EstadoDeCarga(
            cargando = sinDatos && estado.cargando,
            error = if (sinDatos && estado.error != null) textoDeError(estado.error) else null,
            vacio = if (!sinDatos && estado.ventas.isEmpty()) R.string.auditoria_vacio else null,
            alReintentar = alActualizar,
        ) {
            PullToRefreshBox(isRefreshing = estado.actualizando, onRefresh = alActualizar, modifier = Modifier.fillMaxSize()) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = EspacioDeLaBurbuja), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (estado.datosDesactualizados) item { AvisoDeDatosViejos(Formato.hora(estado.resumen?.actualizadoEn), alActualizar) }
                    item {
                        TarjetaGrifo(Modifier.fillMaxWidth()) {
                            val productos = estado.ventas.mapNotNull { it.second.productos }.distinct().sorted()
                            estado.ventas.forEachIndexed { i, (estacion, venta) ->
                                if (i > 0) HorizontalDivider(color = Divisor)
                                FilaDeVenta(estacion, venta, productos.indexOf(venta.productos))
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun venta(id: Long, hora: String, producto: String, total: String, medio: String, anulada: Boolean = false) = VentaRecienteDto(
    id, "2026-11-25T$hora-05:00", "I1", "Juan Isla", producto, BigDecimal("8.0"), BigDecimal(total), medio, "B001-$id",
    "ACEPTADO", if (anulada) "ANULADA" else "COMPLETADA")

@Preview(showBackground = true, heightDp = 700)
@Composable
private fun AuditoriaPreview() {
    val e = EstacionEnVivoDto(1, "E01", "E01 Sede", false, null,
        HoyDto(3, BigDecimal("500.00"), BigDecimal("30.0"), emptyMap(), null, null, null), emptyList(), emptyList(), 0, emptyList(),
        listOf(venta(1, "16:38:10", "Regular", "138.64", "EFECTIVO"), venta(2, "16:30:00", "Diésel B5", "261.72", "TARJETA"),
            venta(3, "16:10:00", "Regular", "90.00", "EFECTIVO", anulada = true)),
        ComprobantesEnVivoDto(0, 0), emptyList(), "2026-11-25T16:40:00-05:00")
    GrifoTheme {
        AuditoriaContenido(AuditoriaUiState(cargando = false, resumen = ResumenEjecutivoDto("2026-11-25", 1, 0, 4, 4, 3,
            BigDecimal("500.00"), BigDecimal("30.0"), emptyMap(), null, null, 0, listOf(e), "2026-11-25T16:40:00-05:00")), {}, {})
    }
}

@Preview(showBackground = true)
@Composable
private fun AuditoriaErrorPreview() {
    GrifoTheme { AuditoriaContenido(AuditoriaUiState(cargando = false, error = ErrorCarga.SIN_CONEXION), {}, {}) }
}

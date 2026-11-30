package com.tecsup.grifo.movil.ui.estaciones

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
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
import com.tecsup.grifo.movil.ui.componentes.ActualizarCada10Segundos
import com.tecsup.grifo.movil.ui.componentes.AvisoDeDatosViejos
import com.tecsup.grifo.movil.ui.componentes.CabeceraOscura
import com.tecsup.grifo.movil.ui.componentes.EstadoDeCarga
import com.tecsup.grifo.movil.ui.componentes.Formato
import com.tecsup.grifo.movil.ui.componentes.textoDeError
import com.tecsup.grifo.movil.ui.inicio.TarjetaDeSede
import com.tecsup.grifo.movil.ui.theme.GrifoTheme
import com.tecsup.grifo.movil.ui.petroia.EspacioDeLaBurbuja
import java.math.BigDecimal

/** Todas las estaciones; al tocar una se abre su monitor. Se abre desde Inicio, con flecha de volver. */
@Composable
fun EstacionesScreen(viewModel: EstacionesViewModel, alVolver: () -> Unit, alAbrirEstacion: (Int) -> Unit) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    ActualizarCada10Segundos(viewModel::refrescar)
    EstacionesContenido(estado, alVolver, viewModel::actualizar, alAbrirEstacion)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EstacionesContenido(estado: EstacionesUiState, alVolver: () -> Unit, alActualizar: () -> Unit, alAbrirEstacion: (Int) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        CabeceraOscura(stringResource(R.string.estaciones_titulo), alVolver = alVolver)
        val sinDatos = estado.resumen == null
        EstadoDeCarga(
            cargando = sinDatos && estado.cargando,
            error = if (sinDatos && estado.error != null) textoDeError(estado.error) else null,
            vacio = if (!sinDatos && estado.estaciones.isEmpty()) R.string.estaciones_vacio else null,
            alReintentar = alActualizar,
        ) {
            PullToRefreshBox(isRefreshing = estado.actualizando, onRefresh = alActualizar, modifier = Modifier.fillMaxSize()) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = EspacioDeLaBurbuja), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (estado.datosDesactualizados) item { AvisoDeDatosViejos(Formato.hora(estado.resumen?.actualizadoEn), alActualizar) }
                    items(estado.estaciones, key = { it.estacionId }) { TarjetaDeSede(it) { alAbrirEstacion(it.estacionId) } }
                }
            }
        }
    }
}

private fun sede(id: Int, codigo: String, total: String, bloqueada: Boolean = false) = EstacionEnVivoDto(
    id, codigo, "$codigo Sede", bloqueada, if (bloqueada) "Fuga en tanque 2" else null,
    HoyDto(180, BigDecimal(total), BigDecimal("512.4"), emptyMap(), null, null, null),
    emptyList(), emptyList(), 0, emptyList(), emptyList(), ComprobantesEnVivoDto(0, 0), emptyList(), "2026-11-25T16:40:00-05:00")

@Preview(showBackground = true, heightDp = 700)
@Composable
private fun EstacionesPreview() {
    GrifoTheme {
        EstacionesContenido(EstacionesUiState(cargando = false, resumen = ResumenEjecutivoDto("2026-11-25", 2, 1, 7, 8, 287,
            BigDecimal("16240.00"), BigDecimal("912.0"), emptyMap(), null, null, 0,
            listOf(sede(1, "E01", "9420.00"), sede(2, "E02", "6820.00", true)), "2026-11-25T16:40:00-05:00")), {}, {}, {})
    }
}

@Preview(showBackground = true)
@Composable
private fun EstacionesErrorPreview() {
    GrifoTheme { EstacionesContenido(EstacionesUiState(cargando = false, error = ErrorCarga.SIN_CONEXION), {}, {}, {}) }
}

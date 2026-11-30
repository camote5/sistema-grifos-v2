package com.tecsup.grifo.movil.ui.precios

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.remoto.dto.PrecioHistorialDto
import com.tecsup.grifo.movil.datos.remoto.dto.PrecioPorEstacionDto
import com.tecsup.grifo.movil.datos.remoto.dto.ProductoDto
import com.tecsup.grifo.movil.ui.componentes.AlEntrar
import com.tecsup.grifo.movil.ui.componentes.CabeceraOscura
import com.tecsup.grifo.movil.ui.componentes.EstadoDeCarga
import com.tecsup.grifo.movil.ui.componentes.Formato
import com.tecsup.grifo.movil.ui.componentes.GraficoDeEscalones
import com.tecsup.grifo.movil.ui.componentes.MarcaDeEscalon
import com.tecsup.grifo.movil.ui.componentes.PanelDeSelectores
import com.tecsup.grifo.movil.ui.componentes.Pastilla
import com.tecsup.grifo.movil.ui.componentes.PuntoDeEscalon
import com.tecsup.grifo.movil.ui.componentes.SelectorSegmentado
import com.tecsup.grifo.movil.ui.componentes.TarjetaGrifo
import com.tecsup.grifo.movil.ui.componentes.Tono
import com.tecsup.grifo.movil.ui.componentes.textoDeError
import com.tecsup.grifo.movil.ui.theme.Accion
import com.tecsup.grifo.movil.ui.theme.Divisor
import com.tecsup.grifo.movil.ui.theme.GrifoTheme
import com.tecsup.grifo.movil.ui.theme.TextoSecundario
import com.tecsup.grifo.movil.ui.theme.TextoTenue
import com.tecsup.grifo.movil.ui.petroia.EspacioDeLaBurbuja
import java.math.BigDecimal
import java.time.Instant

/** Pestaña Precios: lo que cobra cada sede, sus subidas y bajadas de 30 días y el cambio de precio. */
@Composable
fun PreciosScreen(viewModel: PreciosViewModel, perfil: @Composable () -> Unit) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    AlEntrar(viewModel::refrescarSiViejo)
    PreciosContenido(
        estado, perfil, alActualizar = viewModel::actualizar,
        alElegirSede = viewModel::elegirSede, alElegirProducto = viewModel::elegirProducto,
        alReintentar = viewModel::reintentar, alReintentarHistorial = viewModel::reintentarHistorial,
        alAbrirDialogo = viewModel::abrirDialogo, alCerrarDialogo = viewModel::cerrarDialogo,
        alGuardarPrecio = viewModel::cambiarPrecio, alMostrarMensaje = viewModel::mensajeMostrado,
        alCorregirPrecio = viewModel::corregirPrecio,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreciosContenido(
    estado: PreciosUiState,
    perfil: @Composable () -> Unit,
    alActualizar: () -> Unit,
    alElegirSede: (Int) -> Unit,
    alElegirProducto: (Int) -> Unit,
    alReintentar: () -> Unit,
    alReintentarHistorial: () -> Unit,
    alAbrirDialogo: (Int) -> Unit,
    alCerrarDialogo: () -> Unit,
    alGuardarPrecio: (String, String, String?) -> Unit,
    alMostrarMensaje: () -> Unit,
    alCorregirPrecio: () -> Unit = {},
) {
    val sedes = estado.sedes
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
            CabeceraOscura(titulo = stringResource(R.string.precios_titulo), acciones = { perfil() })
            // El selector de sede se desplaza con el contenido: en horizontal una cabecera alta no deja pantalla.
            val selector: (@Composable () -> Unit)? = if (sedes.isEmpty()) null else {
                {
                    PanelDeSelectores {
                        SelectorSegmentado(sedes.map { it.codigo }, sedes.indexOfFirst { it.id == estado.sedeActiva }.coerceAtLeast(0),
                            { alElegirSede(sedes[it].id) })
                    }
                }
            }
            // Mientras carga, falla o no hay precios (sin lista que desplazar) el selector de sede sigue disponible arriba.
            val sinLista = estado.cargando || estado.error != null || estado.productos.isEmpty() || sedes.isEmpty()
            if (sinLista && selector != null) Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) { selector() }
            EstadoDeCarga(
                cargando = estado.cargando,
                error = estado.error?.let { textoDeError(it) },
                vacio = if (estado.productos.isEmpty() || sedes.isEmpty()) R.string.precios_vacio else null,
                alReintentar = alReintentar,
            ) {
                PullToRefreshBox(isRefreshing = estado.actualizando, onRefresh = alActualizar, modifier = Modifier.fillMaxSize()) {
                    Cuerpo(estado, alElegirProducto, alReintentarHistorial, alAbrirDialogo, alReintentar, selector)
                }
            }
        }
        SnackbarHost(avisos, Modifier.align(Alignment.BottomCenter).padding(bottom = EspacioDeLaBurbuja))
    }
    estado.dialogo?.let { CambiarPrecioDialogo(it, estado.cambioBloqueado, alGuardarPrecio, alCerrarDialogo, alCorregirPrecio) }
}

@Composable
private fun Cuerpo(
    estado: PreciosUiState, alElegirProducto: (Int) -> Unit, alReintentarHistorial: () -> Unit, alAbrirDialogo: (Int) -> Unit,
    alReintentar: () -> Unit,
    selector: (@Composable () -> Unit)?,
) {
    val codigoSede = estado.sedes.firstOrNull { it.id == estado.sedeActiva }?.codigo.orEmpty()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = EspacioDeLaBurbuja), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (selector != null) item(key = "selector") { selector() }
        item { Vigentes(estado, codigoSede, alAbrirDialogo, alReintentar) }
        item { Movimientos(estado, codigoSede, alElegirProducto, alReintentarHistorial) }
        val cambios = estado.movimientos?.cambios.orEmpty().asReversed().take(8)
        if (cambios.isNotEmpty()) item { UltimosCambios(estado.productoDelGrafico?.nombre.orEmpty(), cambios) }
    }
}

@Composable
private fun Vigentes(estado: PreciosUiState, codigoSede: String, alAbrirDialogo: (Int) -> Unit, alReintentar: () -> Unit) {
    TarjetaGrifo(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.precios_vigentes, codigoSede), style = MaterialTheme.typography.titleMedium)
        estado.vigentes.forEachIndexed { i, fila ->
            if (i > 0) HorizontalDivider(color = Divisor)
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(fila.producto, style = MaterialTheme.typography.titleSmall)
                    if (fila.vigenteDesde != null) {
                        Text(stringResource(R.string.precios_vigente_desde, Formato.diaMes(fila.vigenteDesde)), color = TextoTenue,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    if (!estado.cambioBloqueado) {
                        val etiqueta = stringResource(R.string.precios_cambiar_de, fila.producto)
                        TextButton(onClick = { alAbrirDialogo(fila.productoId) },
                            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = etiqueta }) {
                            Text(stringResource(R.string.precios_cambiar), color = Accion, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(Formato.soles(fila.precio), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold))
                    Pastilla(stringResource(if (fila.origen == "ESTACION") R.string.precios_origen_estacion else R.string.precios_origen_empresa),
                        if (fila.origen == "ESTACION") Tono.EXITO else Tono.NEUTRO)
                }
            }
        }
        val hora = estado.actualizadoEn?.let { Formato.horaMinuto(it) }
        if (hora != null) {
            if (estado.errorDeActualizacion != null) {
                Text(stringResource(R.string.precios_no_actualizado, hora), color = com.tecsup.grifo.movil.ui.theme.PeligroSobreSuave,
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                TextButton(onClick = alReintentar, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.reintentar)) }
            } else {
                Text(stringResource(R.string.precios_actualizado, hora), color = TextoTenue, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp))
            }
        }
        if (estado.cambioBloqueado) {
            Text(stringResource(R.string.precios_publica_ms), color = TextoSecundario, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun Movimientos(estado: PreciosUiState, codigoSede: String, alElegirProducto: (Int) -> Unit, alReintentar: () -> Unit) {
    val producto = estado.productoDelGrafico
    TarjetaGrifo(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.precios_movimientos), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(if (estado.historialDeEmpresa) R.string.precios_historial_empresa else R.string.precios_historial_sede, codigoSede),
            color = TextoTenue, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            estado.productos.forEach { p ->
                FilterChip(selected = p.id == producto?.id, onClick = { alElegirProducto(p.id) }, label = { Text(p.nombre) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = com.tecsup.grifo.movil.ui.theme.AccionSuave,
                        selectedLabelColor = com.tecsup.grifo.movil.ui.theme.AccionSobreSuave))
            }
        }
        val m = estado.movimientos
        when {
            estado.historialError != null -> {
                Text(stringResource(R.string.precios_historial_error), color = TextoSecundario, modifier = Modifier.padding(top = 12.dp))
                TextButton(onClick = alReintentar, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.reintentar)) }
            }
            m == null -> Unit
            m.sinCambios -> Text(
                if (estado.precioPropioDesde != null) stringResource(R.string.precios_propio_desde, estado.precioPropioDesde)
                else stringResource(R.string.precios_sin_cambios), color = TextoSecundario,
                style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 12.dp))
            else -> {
                Grafico(m, producto?.nombre.orEmpty(), codigoSede)
                Estadisticas(m)
            }
        }
    }
}

@Composable
private fun Grafico(m: MovimientosDePrecio, producto: String, sede: String) {
    val recursos = LocalContext.current.resources
    val desde = m.desde.toInstant().toEpochMilli()
    val puntos = buildList {
        add(PuntoDeEscalon(m.instanteInicial?.toInstant()?.toEpochMilli() ?: desde, m.precioInicial!!.toFloat()))
        m.cambios.forEach { add(PuntoDeEscalon(it.instante.toInstant().toEpochMilli(), it.nuevo.toFloat())) }
    }
    val marcas = m.cambios.map {
        MarcaDeEscalon(it.instante.toInstant().toEpochMilli(), it.nuevo.toFloat(),
            (if (it.sube) "▲ " else "▼ ") + Formato.precio(it.diferencia.abs()), it.sube)
    }
    val descripcionCambios = listOf(recursos.getString(R.string.precios_grafico_inicio, Formato.soles(m.precioInicial))) +
        m.cambios.map {
            recursos.getString(R.string.precios_grafico_cambio,
                recursos.getString(if (it.sube) R.string.precios_subio else R.string.precios_bajo),
                Formato.diaYMes(it.instante), Formato.soles(it.nuevo))
        }
    GraficoDeEscalones(
        puntos = puntos, marcas = marcas, desdeMs = desde, hastaMs = m.hasta.toInstant().toEpochMilli(),
        minimo = m.minimo!!.toFloat(), maximo = m.maximo!!.toFloat(),
        etiquetaMinimo = Formato.precio(m.minimo), etiquetaMaximo = Formato.precio(m.maximo),
        etiquetaDesde = Formato.diaYMes(m.desde), etiquetaHasta = Formato.diaYMes(m.hasta),
        descripcion = stringResource(R.string.precios_grafico_descripcion, producto, sede, descripcionCambios.joinToString(", ")),
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun Estadisticas(m: MovimientosDePrecio) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val variacion = m.variacion
        val sube = variacion != null && variacion.signum() > 0
        Dato(stringResource(R.string.precios_variacion), Modifier.weight(1f)) {
            if (variacion == null) Text("—") else Text(
                (if (variacion.signum() > 0) "▲ " else if (variacion.signum() < 0) "▼ " else "") + Formato.precio(variacion.abs()) +
                    (m.variacionPorcentaje?.let { " · ${it.abs().setScale(1, java.math.RoundingMode.HALF_UP).toPlainString()} %" } ?: ""),
                color = if (sube) Tono.EXITO.texto else if (variacion.signum() < 0) Tono.BAJA.texto else TextoSecundario,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold))
        }
        Dato(stringResource(R.string.precios_min_max), Modifier.weight(1f)) {
            Text("${Formato.precio(m.minimo)} · ${Formato.precio(m.maximo)}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold))
        }
        Dato(stringResource(R.string.precios_cambios), Modifier.weight(1f)) {
            Text(stringResource(R.string.precios_cambios_cifra, m.subidas, m.bajadas),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold))
        }
    }
}

@Composable
private fun Dato(etiqueta: String, modifier: Modifier, valor: @Composable () -> Unit) {
    Column(modifier) {
        Text(etiqueta, color = TextoTenue, style = MaterialTheme.typography.labelSmall)
        valor()
    }
}

@Composable
private fun UltimosCambios(producto: String, cambios: List<CambioDePrecio>) {
    TarjetaGrifo(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.precios_ultimos_cambios), style = MaterialTheme.typography.titleMedium)
        cambios.forEachIndexed { i, c ->
            if (i > 0) HorizontalDivider(color = Divisor)
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${Formato.diaMes(c.instante.toString())} · $producto", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text((if (c.sube) "▲ " else "▼ ") + Formato.precio(c.diferencia.abs()) + " · " + c.porcentaje.abs().toPlainString() + " %",
                    color = if (c.sube) Tono.EXITO.texto else Tono.BAJA.texto,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold))
            }
        }
    }
}

private fun ejemplo(): PreciosUiState {
    val productos = listOf(ProductoDto(1, "REG", "Regular", null), ProductoDto(2, "PRE", "Premium", null), ProductoDto(3, "DB5", "Diésel B5", null))
    fun p(id: Int, cod: String, precio: String, origen: String = "ESTACION") =
        PrecioPorEstacionDto(id, cod, "Sede $cod", BigDecimal(precio), "2026-11-19T06:10:00-05:00", origen)
    val historial = listOf(
        PrecioHistorialDto(BigDecimal("17.33"), "2026-11-19T06:10:00-05:00", null, true, 1),
        PrecioHistorialDto(BigDecimal("16.89"), "2026-11-08T06:10:00-05:00", "2026-11-19T06:10:00-05:00", false, 1),
        PrecioHistorialDto(BigDecimal("17.12"), "2026-11-01T06:10:00-05:00", "2026-11-08T06:10:00-05:00", false, 1),
        PrecioHistorialDto(BigDecimal("16.98"), "2026-09-10T06:10:00-05:00", "2026-11-01T06:10:00-05:00", false, 1),
    )
    return PreciosUiState(
        cargando = false, productos = productos, sedeId = 2, productoGraficoId = 1,
        porEstacion = mapOf(1 to listOf(p(1, "E01", "17.33"), p(2, "E02", "17.33", "EMPRESA")),
            2 to listOf(p(1, "E01", "18.05"), p(2, "E02", "18.05")), 3 to listOf(p(1, "E01", "21.81"), p(2, "E02", "21.81", "EMPRESA"))),
        historial = historial, movimientos = movimientosDe(historial, Instant.parse("2026-11-25T20:00:00Z")),
    )
}

@Preview(showBackground = true, heightDp = 1200)
@Composable
private fun PreciosPreview() {
    GrifoTheme { PreciosContenido(ejemplo(), {}, {}, {}, {}, {}, {}, {}, {}, { _, _, _ -> }, {}) }
}

@Preview(showBackground = true, heightDp = 900)
@Composable
private fun PreciosSinCambiosPreview() {
    GrifoTheme { PreciosContenido(ejemplo().copy(historial = emptyList(), movimientos = movimientosDe(emptyList(), Instant.parse("2026-11-25T20:00:00Z"))),
        {}, {}, {}, {}, {}, {}, {}, {}, { _, _, _ -> }, {}) }
}

@Preview(showBackground = true)
@Composable
private fun PreciosErrorPreview() {
    GrifoTheme { PreciosContenido(PreciosUiState(cargando = false, error = ErrorCarga.SIN_CONEXION), {}, {}, {}, {}, {}, {}, {}, {}, { _, _, _ -> }, {}) }
}

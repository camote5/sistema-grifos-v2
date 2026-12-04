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
import androidx.compose.foundation.lazy.LazyListScope
import android.content.res.Resources
import com.tecsup.grifo.movil.ui.componentes.CargandoEnLista
import com.tecsup.grifo.movil.ui.componentes.MensajeDeEstado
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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import com.tecsup.grifo.movil.datos.PeriodoDeVentas
import com.tecsup.grifo.movil.datos.remoto.dto.VolumenDto
import com.tecsup.grifo.movil.ui.componentes.GraficoDeLineas
import com.tecsup.grifo.movil.ui.componentes.PanelDeSelectores
import com.tecsup.grifo.movil.ui.componentes.LeyendaDeLinea
import com.tecsup.grifo.movil.ui.componentes.LineaDeGrafico
import com.tecsup.grifo.movil.ui.theme.ColoresCombustible
import com.tecsup.grifo.movil.ui.theme.PeligroSobreSuave
import com.tecsup.grifo.movil.ui.theme.PeligroSuave
import com.tecsup.grifo.movil.ui.theme.TextoSobreOscuro
import com.tecsup.grifo.movil.ui.petroia.EspacioDeLaBurbuja
import java.math.BigDecimal

private val COLORES_DE_MEDIO = mapOf(
    "EFECTIVO" to Tinta, "TARJETA" to Accion, "BILLETERA" to Color(0xFF0F766E), "CREDITO" to Color(0xFFC2410C), "MIXTO" to Color(0xFF7E22CE),
    "BOLETA" to Tinta, "FACTURA" to Accion,
)

/** Lo que la pantalla le pide al ViewModel. */
data class AccionesDeVentas(
    val elegirTipo: (TipoDePeriodo) -> Unit = {},
    val anterior: () -> Unit = {},
    val siguiente: () -> Unit = {},
    val elegirSede: (Int?) -> Unit = {},
    val actualizar: () -> Unit = {},
)

/** Pestaña Ventas: estadísticas por período (Hoy, Semana, Mes) y sede. «Hoy» se actualiza cada 10 s mientras se ve. */
@Composable
fun VentasScreen(
    viewModel: VentasViewModel,
    perfil: @Composable () -> Unit,
    comparar: CompararViewModel? = null,
    alPreguntarAPetroIA: (String) -> Unit = {},
) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    ActualizarCada10Segundos(viewModel::refrescar)
    val acciones = remember(viewModel) {
        AccionesDeVentas(viewModel::elegirTipo, viewModel::anterior, viewModel::siguiente, viewModel::elegirSede, viewModel::actualizar)
    }
    // Período o Comparar: un estado de la pantalla, que sobrevive al giro.
    var modoComparar by rememberSaveable { mutableStateOf(false) }
    val estadoComparar = comparar?.estado?.collectAsStateWithLifecycle()?.value
    val accionesComparar = remember(comparar) {
        comparar?.let { c ->
            AccionesDeComparar(c::elegirTipo, c::moverMesA, c::moverMesB, c::moverAnioA, c::moverAnioB, c::elegirRango,
                c::elegirSedeDeAnios, c::reintentar, alPreguntarAPetroIA)
        } ?: AccionesDeComparar()
    }
    LaunchedEffect(modoComparar) { if (modoComparar) comparar?.abrir() }
    VentasContenido(estado, acciones, perfil, modoComparar, { modoComparar = it }, estadoComparar, accionesComparar)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VentasContenido(
    estado: VentasUiState,
    acciones: AccionesDeVentas,
    perfil: @Composable () -> Unit,
    modoComparar: Boolean = false,
    alCambiarModo: (Boolean) -> Unit = {},
    comparar: CompararUiState? = null,
    accionesComparar: AccionesDeComparar = AccionesDeComparar(),
) {
    val recursos = LocalContext.current.resources
    Column(Modifier.fillMaxSize()) {
        // Solo el título queda fijo: los selectores se desplazan con el contenido (en horizontal no sobraría pantalla).
        CabeceraOscura(titulo = stringResource(R.string.ventas_titulo), acciones = { perfil() })
        // En vivo manda el resumen; en los demás períodos, el reporte de lo elegido. Sin datos se ve cargando o el error.
        val sinDatos = if (estado.enVivo) estado.resumen == null else estado.totales == null
        val errorSinDatos = if (estado.enVivo) estado.error else estado.errorSinDatos
        val cargando = sinDatos && errorSinDatos == null && (if (estado.enVivo) estado.cargando else estado.cargandoPeriodo || estado.totales == null)
        val vacio = estado.enVivo && estado.mostrarVacio
        val sede = estado.nombreDeSedeElegida ?: stringResource(R.string.ventas_sede_todas)
        val rotuloDeDatos = Formato.rotulo(recursos, estado.rotuloDeDatos)
        // Una sola lista para todos los estados: el nodo de los selectores (con su clave) es el mismo mientras llegan
        // los datos, así que no se recrea y se conservan el foco y la posición de TalkBack.
        PullToRefreshBox(isRefreshing = estado.actualizando, onRefresh = acciones.actualizar, modifier = Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = EspacioDeLaBurbuja), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item(key = "selectores") { Selectores(estado, acciones, modoComparar && comparar != null, alCambiarModo.takeIf { comparar != null }, comparar, accionesComparar) }
                if (modoComparar && comparar != null) {
                    itemsDeComparar(comparar, accionesComparar)
                    return@LazyColumn
                }
                when {
                    cargando -> item(key = "estado") { CargandoEnLista() }
                    sinDatos && errorSinDatos != null -> item(key = "estado") {
                        MensajeDeEstado(stringResource(textoDeError(errorSinDatos)), Modifier.fillMaxWidth(),
                            stringResource(R.string.reintentar), acciones.actualizar)
                    }
                    vacio -> item(key = "estado") { MensajeDeEstado(stringResource(R.string.ventas_vacio), Modifier.fillMaxWidth()) }
                    estado.enVivo -> itemsEnVivo(estado, acciones.actualizar, recursos)
                    else -> itemsDePeriodo(estado, acciones.actualizar, recursos, rotuloDeDatos, sede)
                }
            }
        }
    }
}

@Composable
private fun Selectores(
    estado: VentasUiState, acciones: AccionesDeVentas, modoComparar: Boolean, alCambiarModo: ((Boolean) -> Unit)?,
    comparar: CompararUiState?, accionesComparar: AccionesDeComparar,
) {
    val recursos = LocalContext.current.resources
    val sedes = estado.sedes
    val opcionesDeSede = listOf(stringResource(R.string.inicio_sede_todas)) + sedes.map { it.codigo }
    val tipos = listOf(stringResource(R.string.ventas_periodo_hoy), stringResource(R.string.ventas_periodo_semana), stringResource(R.string.ventas_periodo_mes))
    PanelDeSelectores {
        if (alCambiarModo != null) {
            SelectorSegmentado(listOf(stringResource(R.string.ventas_modo_periodo), stringResource(R.string.ventas_modo_comparar)),
                if (modoComparar) 1 else 0, { alCambiarModo(it == 1) })
        }
        if (modoComparar && comparar != null) {
            SelectoresDeComparar(comparar, accionesComparar)
            return@PanelDeSelectores
        }
        SelectorSegmentado(tipos, estado.tipo.ordinal, { acciones.elegirTipo(TipoDePeriodo.entries[it]) })
        NavegadorDePeriodo(Formato.rotulo(recursos, estado.rotulo), estado.puedeAvanzar, acciones.anterior, acciones.siguiente)
        if (sedes.isNotEmpty()) {
            SelectorSegmentado(opcionesDeSede, sedes.indexOfFirst { it.id == estado.sedeId } + 1, { acciones.elegirSede(sedes.getOrNull(it - 1)?.id) })
        }
    }
}

@Composable
internal fun NavegadorDePeriodo(rotulo: String, puedeAvanzar: Boolean, alAnterior: () -> Unit, alSiguiente: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = alAnterior, modifier = Modifier.size(48.dp)) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.ventas_periodo_anterior), tint = Color.White)
        }
        Text(rotulo, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, color = Color.White, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleSmall)
        IconButton(onClick = alSiguiente, enabled = puedeAvanzar, modifier = Modifier.size(48.dp)) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.ventas_periodo_siguiente),
                tint = if (puedeAvanzar) Color.White else TextoSobreOscuro.copy(alpha = 0.4f))
        }
    }
}

/** Datos en una cuadrícula de dos columnas: ningún valor queda en una columna estrecha ni se parte a media palabra. */
@Composable
private fun CuadriculaDeDatos(datos: List<Triple<String, String, @Composable (() -> Unit)?>>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        datos.chunked(2).forEach { fila ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                fila.forEach { (etiqueta, valor, extra) ->
                    Column(Modifier.weight(1f)) {
                        Text(etiqueta, color = TextoTenue, style = MaterialTheme.typography.labelSmall)
                        Text(valor, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold), modifier = Modifier.padding(top = 2.dp))
                        extra?.invoke()
                    }
                }
                if (fila.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** Hoy: lo que ya había (cifras y barras por sede en vivo, medios de pago, últimas ventas) y, si llegó, lo del reporte del día. */
private fun LazyListScope.itemsEnVivo(estado: VentasUiState, alReintentar: () -> Unit, recursos: Resources) {
    val indicadores = estado.indicadores ?: return
    run {
        if (estado.datosDesactualizados) item { AvisoDeDatosViejos(Formato.hora(estado.resumen?.actualizadoEn), alReintentar) }
        item {
            TarjetaGrifo(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ventas_total_etiqueta), color = TextoTenue, style = MaterialTheme.typography.labelMedium)
                Text(Formato.soles(indicadores.total), fontSize = 30.sp, fontWeight = FontWeight.ExtraBold,
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 30.sp, lineHeight = 36.sp), modifier = Modifier.padding(top = 4.dp))
                if (indicadores.variacion != null) Variacion(indicadores.variacion, stringResource(R.string.indicador_vs_ayer))
                else Text(stringResource(R.string.indicador_sin_dato_ayer), color = TextoSecundario, style = MaterialTheme.typography.labelMedium)
                CuadriculaDeDatos(listOfNotNull(
                    Triple(stringResource(R.string.indicador_volumen), Formato.volumenes(indicadores.volumenes, indicadores.galones), null),
                    Triple(stringResource(R.string.indicador_comprobantes), indicadores.comprobantes.toString(), null),
                    estado.ticketDeHoy?.let { Triple(stringResource(R.string.indicador_ticket), Formato.soles(it), null) },
                ), Modifier.padding(top = 14.dp))
            }
        }
        itemsDeTarjetasPorSede(estado, recursos)
        item {
            TarjetaGrifo(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ventas_por_sede), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 12.dp))
                val filas = estado.barrasPorSede.map { b -> FilaDeBarra(b.nombre, Formato.soles(b.total), b.proporcion, Accion) }
                GraficoDeBarras(filas, stringResource(R.string.ventas_por_sede_descripcion,
                    estado.barrasPorSede.joinToString("; ") { "${it.nombre} ${Formato.soles(it.total)}" }))
            }
        }
        if (estado.combustible.isNotEmpty()) item { CombustibleCard(estado) }
        if (estado.mediosDePago.isNotEmpty()) item { RepartoCard(stringResource(R.string.ventas_por_medio), estado.mediosDePago, Formato::medioDePago) }
        if (estado.comprobantes.isNotEmpty()) item { RepartoCard(stringResource(R.string.ventas_por_comprobante), estado.comprobantes, { Formato.comprobante(recursos, it) }) }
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

/** Semana, mes o un día pasado: totales, ventas por día y sede, combustible, medio de pago y comprobante. */
private fun LazyListScope.itemsDePeriodo(estado: VentasUiState, alReintentar: () -> Unit, recursos: Resources, rotuloDeDatos: String, sede: String) {
    val totales = estado.totales ?: return
    run {
        if (estado.datosDesactualizados) item {
            TarjetaGrifo(Modifier.fillMaxWidth(), fondo = PeligroSuave, borde = PeligroSobreSuave) {
                Text(stringResource(R.string.ventas_periodo_datos_viejos, rotuloDeDatos, sede), color = PeligroSobreSuave,
                    style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = alReintentar, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.reintentar), color = PeligroSobreSuave, fontWeight = FontWeight.Bold)
                }
            }
        } else if (estado.cargandoOtroPeriodo) item {
            val descripcion = stringResource(R.string.ventas_actualizando)
            LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = descripcion })
        }
        if (estado.sinVentas) {
            item {
                TarjetaGrifo(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.ventas_sin_ventas), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.ventas_sin_ventas_detalle, "$rotuloDeDatos · $sede"), color = TextoSecundario,
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                }
            }
            return@run
        }
        item { TotalesDelPeriodo(totales, rotuloDeDatos, sede) }
        itemsDeTarjetasPorSede(estado, recursos)
        item { VentasPorDiaCard(estado) }
        if (estado.combustible.isNotEmpty()) item { CombustibleCard(estado) }
        if (estado.mediosDePago.isNotEmpty()) item { RepartoCard(stringResource(R.string.ventas_por_medio), estado.mediosDePago, Formato::medioDePago) }
        if (estado.comprobantes.isNotEmpty()) item { RepartoCard(stringResource(R.string.ventas_por_comprobante), estado.comprobantes, { Formato.comprobante(recursos, it) }) }
    }
}

/**
 * Con «Todas»: una tarjeta por sede con su total, ventas, ticket y variación frente al período anterior (de los reportes
 * de cada sede). Si fallan, una línea; las demás cifras siguen.
 */
private fun LazyListScope.itemsDeTarjetasPorSede(estado: VentasUiState, recursos: Resources) {
    if (estado.sedeId != null) return
    val tarjetas = estado.tarjetasPorSede
    if (tarjetas.isEmpty()) {
        if (estado.errorPorSede != null) item(key = "sedes-error") {
            Text(stringResource(R.string.ventas_tarjetas_error), color = TextoSecundario, style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    item(key = "sedes-titulo") {
        Text(stringResource(R.string.ventas_tarjetas_sede, Formato.rotulo(recursos, estado.rotulo)), style = MaterialTheme.typography.titleMedium)
    }
    tarjetas.forEach { t -> item(key = "sede-${t.sedeId}") { TarjetaDeSedeCard(t, estado.periodo, estado.enVivo) } }
}

@Composable
private fun TarjetaDeSedeCard(t: TarjetaDeSede, periodo: PeriodoDeVentas, enVivo: Boolean) {
    TarjetaGrifo(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(t.nombre, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(Formato.soles(t.total), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold))
        }
        val sufijo = stringResource(when {
            enVivo -> R.string.indicador_vs_ayer
            periodo is PeriodoDeVentas.Dia -> R.string.ventas_vs_dia
            periodo is PeriodoDeVentas.Semana -> R.string.ventas_vs_semana
            else -> R.string.ventas_vs_mes
        })
        when {
            t.variacion != null -> Variacion(t.variacion, sufijo)
            enVivo -> Text(stringResource(R.string.indicador_sin_dato_ayer), color = TextoSecundario, style = MaterialTheme.typography.labelMedium)
            t.anteriorCompleto != null -> Text(stringResource(R.string.ventas_anterior_completo, Formato.soles(t.anteriorCompleto)),
                color = TextoSecundario, style = MaterialTheme.typography.labelMedium)
            else -> Text(stringResource(R.string.ventas_sin_dato_anterior), color = TextoSecundario, style = MaterialTheme.typography.labelMedium)
        }
        CuadriculaDeDatos(listOf(
            Triple(stringResource(R.string.ventas_tarjeta_ventas), t.ventas.toString(), null),
            Triple(stringResource(R.string.indicador_ticket), t.ticketPromedio?.let { Formato.soles(it) } ?: "—", null),
        ), Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun TotalesDelPeriodo(totales: TotalesVista, rotulo: String, sede: String) {
    val recursos = LocalContext.current.resources
    TarjetaGrifo(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.ventas_total_periodo, rotulo, sede), color = TextoTenue, style = MaterialTheme.typography.labelMedium)
        Text(Formato.soles(totales.total), fontSize = 30.sp, fontWeight = FontWeight.ExtraBold,
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 30.sp, lineHeight = 36.sp), modifier = Modifier.padding(top = 4.dp))
        val sufijo = stringResource(when (totales.periodo) {
            is PeriodoDeVentas.Dia -> R.string.ventas_vs_dia
            is PeriodoDeVentas.Semana -> R.string.ventas_vs_semana
            is PeriodoDeVentas.Mes -> R.string.ventas_vs_mes
        })
        when {
            totales.variacion != null -> Variacion(totales.variacion, sufijo)
            // En curso no hay flecha: el período a medias no se compara con el anterior completo; se da su total.
            totales.anteriorCompleto != null -> Text(stringResource(R.string.ventas_anterior_completo, Formato.soles(totales.anteriorCompleto)),
                color = TextoSecundario, style = MaterialTheme.typography.labelMedium)
            else -> Text(stringResource(R.string.ventas_sin_dato_anterior), color = TextoSecundario, style = MaterialTheme.typography.labelMedium)
        }
        CuadriculaDeDatos(listOf(
            Triple(stringResource(R.string.indicador_volumen), Formato.volumenes(totales.volumenes, totales.galones), {
                // Cada unidad con lo suyo: gal y m³ nunca se mezclan.
                totales.variacionesPorUnidad.forEach { Variacion(it.variacion, "${Formato.unidad(it.unidad)} $sufijo") }
                if (totales.volumenesAnteriorCompleto.isNotEmpty()) {
                    Text(stringResource(R.string.ventas_volumen_anterior_completo, Formato.volumenes(totales.volumenesAnteriorCompleto, null)),
                        color = TextoSecundario, style = MaterialTheme.typography.labelSmall)
                }
            }),
            Triple(stringResource(R.string.indicador_comprobantes), totales.comprobantes.toString(), if (totales.anuladas > 0) ({
                Text(recursos.getQuantityString(R.plurals.ventas_anuladas, totales.anuladas.toInt(), totales.anuladas.toInt()),
                    color = TextoSecundario, style = MaterialTheme.typography.labelSmall)
            }) else null),
            Triple(stringResource(R.string.indicador_ticket), totales.ticketPromedio?.let { Formato.soles(it) } ?: "—", null),
        ), Modifier.padding(top = 14.dp))
    }
}

/** Una línea por sede si el período tiene varios días; las barras por sede si es un día suelto. */
@Composable
private fun VentasPorDiaCard(estado: VentasUiState) {
    val lineas = estado.lineas
    val barras = estado.barrasDelDia
    if (lineas == null && barras.isEmpty()) return
    TarjetaGrifo(Modifier.fillMaxWidth()) {
        Text(stringResource(if (lineas != null) R.string.ventas_por_dia else R.string.ventas_por_sede), style = MaterialTheme.typography.titleMedium)
        if (lineas != null) {
            val recursos = LocalContext.current.resources
            val dibujos = lineas.series.map { LineaDeGrafico(it.nombre, it.proporciones, it.color, it.punteado, lineas.ultimoEnCurso) }
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                dibujos.forEach { LeyendaDeLinea(it) }
            }
            val desde = Formato.diaMesCorto(recursos, lineas.dias.first()); val hasta = Formato.diaMesCorto(recursos, lineas.dias.last())
            // Cada monto lleva su día; si el último punto es hoy, la descripción dice que aún no termina.
            val cifras = lineas.series.joinToString("; ") { serie ->
                recursos.getString(R.string.ventas_serie_descripcion, serie.nombre, serie.montos.zip(lineas.dias).joinToString(", ") { (monto, dia) ->
                    "${Formato.diaMesCorto(recursos, dia)} ${Formato.soles(monto)}"
                })
            } + if (lineas.ultimoEnCurso) " " + recursos.getString(R.string.ventas_grafico_hoy_en_curso) else ""
            GraficoDeLineas(dibujos, stringResource(R.string.ventas_grafico_maximo, Formato.soles(lineas.maximo)), desde, hasta,
                stringResource(R.string.ventas_por_dia_descripcion, desde, hasta, cifras), Modifier.padding(top = 8.dp))
            estado.mejorDia?.let { mejor ->
                val dia = Formato.diaDeSemana(LocalContext.current.resources, mejor.fecha)
                Text(stringResource(if (estado.sedeId == null && lineas.series.size > 1) R.string.ventas_mejor_dia_todas else R.string.ventas_mejor_dia_sede,
                    dia, Formato.soles(mejor.total)), color = TextoSecundario, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 6.dp))
            }
        } else {
            Box(Modifier.padding(top = 12.dp)) {
                GraficoDeBarras(barras.map { FilaDeBarra(it.nombre, Formato.soles(it.total), it.proporcion, Accion) },
                    stringResource(R.string.ventas_por_sede_dia_descripcion, Formato.rotulo(LocalContext.current.resources, estado.rotuloDeDatos),
                        barras.joinToString("; ") { "${it.nombre} ${Formato.soles(it.total)}" }))
            }
        }
    }
}

@Composable
private fun CombustibleCard(estado: VentasUiState) {
    TarjetaGrifo(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.ventas_por_combustible), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 12.dp))
        val filas = estado.combustible.mapIndexed { i, f ->
            val volumen = Formato.volumenes(listOf(VolumenDto(f.unidad, f.cantidad)), null)
            FilaDeBarra(f.nombre, stringResource(R.string.ventas_combustible_fila, Formato.soles(f.importe), volumen), f.proporcion,
                ColoresCombustible[i % ColoresCombustible.size])
        }
        GraficoDeBarras(filas, stringResource(R.string.ventas_por_combustible_descripcion, filas.joinToString("; ") { "${it.etiqueta} ${it.valor}" }))
    }
}

/** Una barra apilada con su leyenda y los montos: medio de pago o tipo de comprobante. */
@Composable
private fun RepartoCard(titulo: String, partes: List<MedioDePagoVista>, nombre: (String?) -> String) {
    val recursos = LocalContext.current.resources
    TarjetaGrifo(Modifier.fillMaxWidth()) {
        Text(titulo, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 10.dp))
        val leyenda = partes.map { recursos.getString(R.string.ventas_medio_leyenda, nombre(it.medio), it.porcentaje) }
        GraficoApilado(partes.map { TramoApilado(it.proporcion, COLORES_DE_MEDIO[it.medio] ?: TextoSecundario) },
            stringResource(R.string.ventas_reparto_descripcion, titulo,
                partes.joinToString(", ") { "${nombre(it.medio)} ${Formato.soles(it.monto)}, ${it.porcentaje} %" }))
        Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            partes.forEachIndexed { i, m ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(COLORES_DE_MEDIO[m.medio] ?: TextoSecundario))
                    Text(leyenda[i], Modifier.padding(start = 8.dp).weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Text(Formato.soles(m.monto), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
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

@Preview(showBackground = true, heightDp = 1500)
@Composable
private fun VentasPreview() {
    GrifoTheme { VentasContenido(ejemplo(), AccionesDeVentas(), {}) }
}

@Preview(showBackground = true)
@Composable
private fun VentasVaciasPreview() {
    GrifoTheme { VentasContenido(ejemplo().let { it.copy(resumen = it.resumen!!.copy(ventas = 0, detalle = it.resumen!!.detalle.map { e -> e.copy(hoy = e.hoy.copy(ventas = 0)) })) }, AccionesDeVentas(), {}) }
}

@Preview(showBackground = true)
@Composable
private fun VentasErrorPreview() {
    GrifoTheme { VentasContenido(VentasUiState(cargando = false, error = ErrorCarga.SIN_CONEXION), AccionesDeVentas(), {}) }
}

private fun ejemploDeSemana(): VentasUiState {
    val hoy = java.time.LocalDate.of(2026, 11, 26)
    val periodo = PeriodoDeVentas.Semana.de(hoy)
    val dias = listOf("2026-11-23" to ("9100.00" to "4800.00"), "2026-11-24" to ("9800.00" to "5200.00"), "2026-11-25" to ("11600.00" to "7700.00"),
        "2026-11-26" to ("9420.00" to "6820.00"))
    val serie = dias.flatMap { (fecha, montos) ->
        listOf(com.tecsup.grifo.movil.datos.remoto.dto.PuntoDeSerieDto(fecha, 1, "E01", 150, BigDecimal(montos.first), listOf(VolumenDto("GAL", BigDecimal("500.00")))),
            com.tecsup.grifo.movil.datos.remoto.dto.PuntoDeSerieDto(fecha, 2, "E02", 90, BigDecimal(montos.second), listOf(VolumenDto("GAL", BigDecimal("300.00")))))
    }
    val reporte = com.tecsup.grifo.movil.datos.remoto.dto.ReporteDto(
        com.tecsup.grifo.movil.datos.remoto.dto.PeriodoInfoDto("SEMANAL", "2026-W48", "2026-11-23", "2026-11-29", null, null),
        com.tecsup.grifo.movil.datos.remoto.dto.VentasDelReporteDto(960, 3, BigDecimal("64440.00"),
            mapOf("EFECTIVO" to BigDecimal("33000.00"), "TARJETA" to BigDecimal("17400.00"), "BILLETERA" to BigDecimal("8040.00"), "CREDITO" to BigDecimal("6000.00")),
            mapOf("BOLETA" to BigDecimal("51000.00"), "FACTURA" to BigDecimal("13440.00")), BigDecimal("67.13")),
        com.tecsup.grifo.movil.datos.remoto.dto.ComparacionDto("2026-W47", 1100, BigDecimal("71000.00"), BigDecimal("3900.00"), BigDecimal("-9.2"), BigDecimal("-8.0")),
        com.tecsup.grifo.movil.datos.remoto.dto.CombustibleDelReporteDto(BigDecimal("3600.000"),
            listOf(com.tecsup.grifo.movil.datos.remoto.dto.ProductoDelReporteDto("G90", "Regular", BigDecimal("2000.000"), BigDecimal("34660.00"), "GAL"),
                com.tecsup.grifo.movil.datos.remoto.dto.ProductoDelReporteDto("DB5", "Diésel B5", BigDecimal("1600.000"), BigDecimal("29780.00"), "GAL")),
            listOf(VolumenDto("GAL", BigDecimal("3600.00")))))
    return ejemplo().copy(hoy = hoy, periodo = periodo,
        datos = DatosDePeriodo(periodo, null, reporte, serie, emptyList(), java.time.Instant.parse("2026-11-26T21:00:00Z")))
}

@Preview(showBackground = true, heightDp = 1700)
@Composable
private fun VentasSemanaPreview() {
    GrifoTheme { VentasContenido(ejemploDeSemana(), AccionesDeVentas(), {}) }
}

@Preview(showBackground = true, heightDp = 700)
@Composable
private fun VentasSemanaSinVentasPreview() {
    val base = ejemploDeSemana()
    val reporte = base.datos!!.reporte
    GrifoTheme {
        VentasContenido(base.copy(datos = base.datos.copy(serie = emptyList(),
            reporte = reporte.copy(ventas = reporte.ventas.copy(cantidad = 0, total = BigDecimal.ZERO, ticketPromedio = null),
                comparacion = reporte.comparacion.copy(variacionTotal = null)))), AccionesDeVentas(), {})
    }
}

@Preview(showBackground = true, heightDp = 900)
@Composable
private fun VentasSemanaSinConexionPreview() {
    val base = ejemploDeSemana()
    GrifoTheme { VentasContenido(base.copy(periodo = base.periodo.anterior(), errorPeriodo = ErrorCarga.SIN_CONEXION), AccionesDeVentas(), {}) }
}

@Preview(showBackground = true, heightDp = 1100)
@Composable
private fun VentasCompararSedesPreview() {
    val sedes = listOf(com.tecsup.grifo.movil.datos.remoto.dto.SedeDeMesesDto(1, "E01", "Estación principal"),
        com.tecsup.grifo.movil.datos.remoto.dto.SedeDeMesesDto(2, "E02", "Sede Norte"))
    val dto = com.tecsup.grifo.movil.datos.remoto.dto.MesesDto("2026-07", "2026-12", sedes, emptyList(), listOf(
        com.tecsup.grifo.movil.datos.remoto.dto.TotalDeSedeDto(1, "E01", 1500, BigDecimal("180000.00"), BigDecimal("120.00")),
        com.tecsup.grifo.movil.datos.remoto.dto.TotalDeSedeDto(2, "E02", 900, BigDecimal("98000.00"), BigDecimal("108.89"))))
    val mes = java.time.YearMonth.of(2026, 12)
    val comparar = CompararUiState(tipo = TipoDeComparacion.SEDES, mesActual = mes,
        sedes = DatosDeSedes(6, mes.minusMonths(5), mes, dto))
    GrifoTheme { VentasContenido(ejemplo(), AccionesDeVentas(), {}, modoComparar = true, comparar = comparar) }
}

@Preview(showBackground = true)
@Composable
private fun VentasCompararNoDisponiblePreview() {
    GrifoTheme {
        VentasContenido(ejemplo(), AccionesDeVentas(), {}, modoComparar = true,
            comparar = CompararUiState(mesActual = java.time.YearMonth.of(2026, 12), noDisponible = true))
    }
}

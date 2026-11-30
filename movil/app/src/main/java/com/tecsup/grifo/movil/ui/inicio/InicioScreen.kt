package com.tecsup.grifo.movil.ui.inicio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.ErrorCarga
import com.tecsup.grifo.movil.datos.remoto.dto.EstacionEnVivoDto
import com.tecsup.grifo.movil.ui.componentes.AvisoDeDatosViejos
import com.tecsup.grifo.movil.ui.componentes.CabeceraOscura
import com.tecsup.grifo.movil.ui.componentes.BarraVertical
import com.tecsup.grifo.movil.ui.componentes.EstadoDeCarga
import com.tecsup.grifo.movil.ui.componentes.GraficoDeBarrasVerticales
import com.tecsup.grifo.movil.ui.componentes.Formato
import com.tecsup.grifo.movil.ui.componentes.IconosGrifo
import com.tecsup.grifo.movil.ui.componentes.Indicador
import com.tecsup.grifo.movil.ui.componentes.IndicadoresDeHoy
import com.tecsup.grifo.movil.ui.componentes.ActualizarCada10Segundos
import com.tecsup.grifo.movil.ui.componentes.PanelDeSelectores
import com.tecsup.grifo.movil.ui.componentes.Pastilla
import com.tecsup.grifo.movil.ui.componentes.SelectorSegmentado
import com.tecsup.grifo.movil.ui.componentes.TarjetaGrifo
import com.tecsup.grifo.movil.ui.componentes.Tono
import com.tecsup.grifo.movil.ui.componentes.Variacion
import com.tecsup.grifo.movil.ui.componentes.textoDeError
import com.tecsup.grifo.movil.ui.theme.Accion
import com.tecsup.grifo.movil.ui.theme.Aviso
import com.tecsup.grifo.movil.ui.theme.AvisoBorde
import com.tecsup.grifo.movil.ui.theme.AvisoFondo
import com.tecsup.grifo.movil.ui.theme.AvisoSuave
import com.tecsup.grifo.movil.ui.theme.Divisor
import com.tecsup.grifo.movil.ui.theme.GrifoTheme
import com.tecsup.grifo.movil.ui.theme.PeligroSobreSuave
import com.tecsup.grifo.movil.ui.theme.PeligroSuave
import com.tecsup.grifo.movil.ui.theme.TextoSecundario
import com.tecsup.grifo.movil.ui.theme.TextoTenue
import com.tecsup.grifo.movil.ui.theme.Tinta
import com.tecsup.grifo.movil.ui.petroia.EspacioDeLaBurbuja
import java.math.BigDecimal
import java.time.LocalTime

/** Pestaña Inicio: el negocio de hoy, por sede. Se actualiza al entrar, cada 10 s mientras se ve y al deslizar. */
@Composable
fun InicioScreen(
    viewModel: InicioViewModel,
    alAbrirEstacion: (Int) -> Unit,
    alAbrirEstaciones: () -> Unit,
    alAbrirEmergencia: () -> Unit,
    alAbrirPrecios: () -> Unit,
    alAbrirVentas: () -> Unit,
    perfil: @Composable () -> Unit,
    alAbrirAsistente: () -> Unit = {},
) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    ActualizarCada10Segundos(viewModel::refrescar)
    val hora = remember { LocalTime.now().hour }
    InicioContenido(
        estado = estado, hora = hora,
        alElegirSede = viewModel::elegirSede, alActualizar = viewModel::actualizar,
        alAbrirEstacion = alAbrirEstacion, alAbrirEstaciones = alAbrirEstaciones,
        alAbrirEmergencia = alAbrirEmergencia, alAbrirPrecios = alAbrirPrecios, alAbrirVentas = alAbrirVentas, perfil = perfil,
        alAbrirAsistente = alAbrirAsistente,
    )
}

/** Sin estado propio: dibuja lo que manda el ViewModel y le avisa de cada evento. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InicioContenido(
    estado: InicioUiState,
    hora: Int,
    alElegirSede: (Int?) -> Unit,
    alActualizar: () -> Unit,
    alAbrirEstacion: (Int) -> Unit,
    alAbrirEstaciones: () -> Unit,
    alAbrirEmergencia: () -> Unit,
    alAbrirPrecios: () -> Unit,
    alAbrirVentas: () -> Unit,
    perfil: @Composable () -> Unit,
    alAbrirAsistente: () -> Unit = {},
) {
    val nombre = estado.nombre.substringBefore(' ')
    val sedes = estado.sedes
    val opciones = listOf(stringResource(R.string.inicio_sede_todas)) + sedes.map { it.codigo }
    val elegida = sedes.indexOfFirst { it.id == estado.sedeId } + 1
    Column(Modifier.fillMaxSize()) {
        CabeceraOscura(
            titulo = stringResource(R.string.inicio_titulo),
            encima = stringResource(saludoDe(hora), nombre).trimEnd(' ', ','),
            acciones = {
                Campana(estado.alertas, if (estado.campanaLlevaAPrecios) alAbrirAsistente else alAbrirEstaciones)
                perfil()
            },
        )
        // El selector de sede se desplaza con el contenido: una cabecera alta no deja pantalla en horizontal.
        val selector: (@Composable () -> Unit)? = if (sedes.isEmpty()) null else {
            { PanelDeSelectores { SelectorSegmentado(opciones, elegida, { alElegirSede(sedes.getOrNull(it - 1)?.id) }) } }
        }
        val sinDatos = estado.resumen == null
        EstadoDeCarga(
            cargando = sinDatos && estado.cargando,
            error = if (sinDatos && estado.error != null) textoDeError(estado.error) else null,
            vacio = null,
            alReintentar = alActualizar,
        ) {
            PullToRefreshBox(isRefreshing = estado.actualizando, onRefresh = alActualizar, modifier = Modifier.fillMaxSize()) {
                Cuerpo(estado, alActualizar, alAbrirEstacion, alAbrirEstaciones, alAbrirEmergencia, alAbrirPrecios, alAbrirVentas, alAbrirAsistente, selector)
            }
        }
    }
}

@Composable
private fun Cuerpo(
    estado: InicioUiState,
    alReintentar: () -> Unit,
    alAbrirEstacion: (Int) -> Unit,
    alAbrirEstaciones: () -> Unit,
    alAbrirEmergencia: () -> Unit,
    alAbrirPrecios: () -> Unit,
    alAbrirVentas: () -> Unit,
    alAbrirAsistente: () -> Unit,
    selector: (@Composable () -> Unit)?,
) {
    val indicadores = estado.indicadores ?: return
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = EspacioDeLaBurbuja),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Sin sedes no hay selector: nada de un elemento vacío que deje un hueco en la lista.
        if (selector != null) item(key = "selector") { selector() }
        if (estado.datosDesactualizados) {
            item { AvisoDeDatosViejos(Formato.hora(estado.resumen?.actualizadoEn), alReintentar) }
        }
        items(estado.avisos.size) { i ->
            AvisoCard(estado.avisos[i]) { aviso ->
                when (aviso) {
                    is AvisoDeInicio.Bloqueo -> alAbrirEmergencia()
                    is AvisoDeInicio.Precios -> alAbrirAsistente()
                    is AvisoDeInicio.Alertas -> if (aviso.estacionId != null) alAbrirEstacion(aviso.estacionId) else alAbrirEstaciones()
                }
            }
        }
        item { Indicadores(indicadores) }
        estado.ventasDeLaSemana?.let { dias -> item { VentasDeLaSemana(dias, alAbrirVentas) } }
        item { PreciosDeHoy(estado, alAbrirPrecios, alReintentar) }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.inicio_estaciones_titulo), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f))
                TextButton(onClick = alAbrirEstaciones, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.inicio_ver_estaciones), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                }
            }
        }
        items(estado.estaciones.size) { i ->
            val estacion = estado.estaciones[i]
            TarjetaDeSede(estacion) { alAbrirEstacion(estacion.estacionId) }
        }
        item {
            Text(stringResource(R.string.actualizado_a_las, Formato.hora(estado.resumen?.actualizadoEn)),
                color = TextoTenue, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Campana(alertas: Long, alTocar: () -> Unit) {
    val descripcion = androidx.compose.ui.platform.LocalContext.current.resources.getQuantityString(R.plurals.inicio_avisos, alertas.toInt(), alertas.toInt())
    Box {
        IconButton(onClick = alTocar, modifier = Modifier.size(48.dp).semantics { contentDescription = descripcion }) {
            Icon(IconosGrifo.Campana, contentDescription = null, tint = Color.White)
        }
        if (alertas > 0) {
            Text(alertas.toString(), color = Aviso, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.TopEnd).offset(x = (-4).dp, y = 4.dp).heightIn(min = 16.dp)
                    .clip(CircleShape).background(AvisoSuave).padding(horizontal = 5.dp))
        }
    }
}

@Composable
private fun AvisoCard(aviso: AvisoDeInicio, alTocar: (AvisoDeInicio) -> Unit) {
    val (titulo, detalle) = when (aviso) {
        is AvisoDeInicio.Bloqueo -> stringResource(R.string.aviso_bloqueo_titulo, aviso.codigo) to
            (aviso.motivo?.let { stringResource(R.string.aviso_bloqueo_detalle, it) } ?: stringResource(R.string.aviso_bloqueo_sin_motivo))
        is AvisoDeInicio.Alertas -> androidx.compose.ui.platform.LocalContext.current.resources
            .getQuantityString(R.plurals.aviso_alertas_titulo, aviso.cantidad.toInt(), aviso.cantidad.toInt()) to stringResource(R.string.aviso_alertas_detalle)
        is AvisoDeInicio.Precios -> androidx.compose.ui.platform.LocalContext.current.resources
            .getQuantityString(R.plurals.aviso_precios_titulo, aviso.cantidad.toInt(), aviso.cantidad.toInt()) to stringResource(R.string.aviso_precios_detalle)
    }
    TarjetaGrifo(Modifier.fillMaxWidth(), fondo = AvisoFondo, borde = AvisoBorde, alTocar = { alTocar(aviso) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Icon(IconosGrifo.Emergencia, contentDescription = null, tint = Color(0xFF92400E), modifier = Modifier.size(24.dp))
            Column {
                Text(titulo, color = Aviso, style = MaterialTheme.typography.titleSmall)
                Text(detalle, color = Aviso, style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.aviso_revisar), color = Aviso, fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
                    style = MaterialTheme.typography.bodyMedium, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                    modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
private fun Indicadores(i: IndicadoresDeHoy) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Indicador(stringResource(R.string.indicador_ventas), Formato.soles(i.total), Modifier.weight(1f)) {
                if (i.variacion != null) Variacion(i.variacion, stringResource(R.string.indicador_vs_ayer))
                else Text(stringResource(R.string.indicador_sin_dato_ayer), color = TextoSecundario, style = MaterialTheme.typography.labelMedium)
            }
            Indicador(stringResource(R.string.indicador_volumen), Formato.volumenes(i.volumenes, i.galones), null, Tono.NEUTRO, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val detalleComprobantes = when {
                i.comprobantesRechazados > 0 -> pluralStringResource(R.plurals.indicador_comprobantes_rechazados, i.comprobantesRechazados.toInt(), i.comprobantesRechazados.toInt()) to Tono.PELIGRO
                i.comprobantesEnCola > 0 -> pluralStringResource(R.plurals.indicador_comprobantes_en_cola, i.comprobantesEnCola.toInt(), i.comprobantesEnCola.toInt()) to Tono.NEUTRO
                else -> null to Tono.NEUTRO
            }
            Indicador(stringResource(R.string.indicador_comprobantes), i.comprobantes.toString(), detalleComprobantes.first,
                detalleComprobantes.second, Modifier.weight(1f))
            val recursos = androidx.compose.ui.platform.LocalContext.current.resources
            val porSede = i.cajasPorSede.filter { it.second > 0 }
                .joinToString(" · ") { recursos.getString(R.string.indicador_cajas_en_sede, it.second, it.first) }
            Indicador(stringResource(R.string.indicador_cajas), i.cajasAbiertas.toString(), porSede.ifEmpty { null },
                Tono.NEUTRO, Modifier.weight(1f))
        }
    }
}

/** Las barras de los últimos 7 días; la de hoy resaltada con su monto. Solo se dibuja si hay datos. */
@Composable
private fun VentasDeLaSemana(dias: List<DiaDeLaSemana>, alVerMas: () -> Unit) {
    val recursos = androidx.compose.ui.platform.LocalContext.current.resources
    val textoHoy = stringResource(R.string.inicio_semana_hoy)
    TarjetaGrifo(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.inicio_semana_titulo), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = alVerMas, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.inicio_semana_ver_mas), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            }
        }
        val descripcion = recursos.getString(R.string.inicio_semana_descripcion, dias.joinToString(", ") {
            if (it.esHoy) recursos.getString(R.string.inicio_semana_hoy_descripcion, Formato.soles(it.total))
            else recursos.getString(R.string.inicio_semana_dia_descripcion, Formato.diaDeSemana(recursos, it.fecha), Formato.soles(it.total))
        })
        GraficoDeBarrasVerticales(
            dias.map { BarraVertical(if (it.esHoy) textoHoy else Formato.inicialDeDia(recursos, it.fecha), it.proporcion, it.esHoy,
                if (it.esHoy) Formato.soles(it.total) else null) },
            descripcion,
        )
    }
}

@Composable
private fun PreciosDeHoy(estado: InicioUiState, alVerTodos: () -> Unit, alReintentar: () -> Unit) {
    TarjetaGrifo(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.inicio_precios_titulo, estado.codigoSedeDePrecios.orEmpty()).trimEnd(' ', '·'),
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = alVerTodos, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.inicio_ver_todos), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            }
        }
        val filas = estado.preciosDeHoy
        when {
            filas.isEmpty() && estado.preciosError != null -> {
                Text(stringResource(R.string.inicio_precios_error), color = TextoSecundario)
                TextButton(onClick = alReintentar, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.reintentar)) }
            }
            filas.isEmpty() && !estado.preciosCargando -> Text(stringResource(R.string.inicio_precios_vacio), color = TextoSecundario)
            else -> {
                filas.forEachIndexed { indice, fila ->
                    if (indice > 0) HorizontalDivider(color = Divisor)
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(fila.producto, style = MaterialTheme.typography.titleSmall.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                            modifier = Modifier.weight(1f))
                        Text(Formato.soles(fila.precio), style = MaterialTheme.typography.titleSmall.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold))
                    }
                }
                val hora = estado.preciosActualizadoEn?.let { Formato.horaMinuto(it) }
                if (estado.preciosError != null && hora != null) {
                    Text(stringResource(R.string.precios_no_actualizado, hora), color = com.tecsup.grifo.movil.ui.theme.PeligroSobreSuave,
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = alReintentar, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.reintentar)) }
                } else if (hora != null) {
                    Text(stringResource(R.string.precios_actualizado, hora), color = TextoTenue, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

/** Una sede con su venta de hoy; al tocarla se abre su monitor. */
@Composable
fun TarjetaDeSede(estacion: EstacionEnVivoDto, alTocar: () -> Unit) {
    val activas = estacion.islas.count { it.activa && it.surtidoresOperativos > 0 }
    TarjetaGrifo(Modifier.fillMaxWidth(), alTocar = alTocar,
        borde = if (estacion.bloqueada) com.tecsup.grifo.movil.ui.theme.Peligro else com.tecsup.grifo.movil.ui.theme.BordeTarjeta) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(estacion.nombre, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (estacion.bloqueada) Pastilla(stringResource(R.string.sede_bloqueada), Tono.PELIGRO, conPunto = true)
            else Pastilla(stringResource(R.string.sede_operando), Tono.EXITO, conPunto = true)
        }
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.sede_venta_hoy), color = TextoTenue, style = MaterialTheme.typography.labelMedium)
                Text(Formato.soles(estacion.hoy.total), style = com.tecsup.grifo.movil.ui.theme.CifraGrande)
            }
            Text(stringResource(R.string.sede_islas_activas, activas, estacion.islas.size), color = TextoSecundario,
                style = MaterialTheme.typography.bodySmall)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = TextoTenue)
        }
    }
}

// ---- Vistas previas con datos de ejemplo ----

private fun ejemplo(): InicioUiState {
    val e1 = com.tecsup.grifo.movil.datos.remoto.dto.EstacionEnVivoDto(
        1, "E01", "E01 Principal", false, null,
        com.tecsup.grifo.movil.datos.remoto.dto.HoyDto(180, BigDecimal("9420.00"), BigDecimal("512.4"), emptyMap(), BigDecimal("8990.00"),
            BigDecimal("4.8"), "2026-11-25T16:40:00-05:00", listOf(com.tecsup.grifo.movil.datos.remoto.dto.VolumenDto("GAL", BigDecimal("512.40")))),
        emptyList(), emptyList(), 0, emptyList(), emptyList(),
        com.tecsup.grifo.movil.datos.remoto.dto.ComprobantesEnVivoDto(2, 0), emptyList(), "2026-11-25T16:40:00-05:00")
    val e2 = e1.copy(estacionId = 2, codigo = "E02", nombre = "E02 Norte", bloqueada = true, bloqueoMotivo = "Fuga en tanque 2",
        hoy = e1.hoy.copy(total = BigDecimal("6820.00")))
    val resumen = com.tecsup.grifo.movil.datos.remoto.dto.ResumenEjecutivoDto(
        "2026-11-25", 2, 1, 7, 8, 287, BigDecimal("16240.00"), BigDecimal("912.0"), emptyMap(), BigDecimal("15500.00"),
        BigDecimal("4.8"), 0, listOf(e1, e2), "2026-11-25T16:40:00-05:00",
        listOf(com.tecsup.grifo.movil.datos.remoto.dto.VolumenDto("GAL", BigDecimal("912.00"))))
    val hoy = java.time.LocalDate.of(2026, 11, 25)
    val semana = (6 downTo 0).map { hoy.minusDays(it.toLong()) }.mapIndexed { i, dia ->
        com.tecsup.grifo.movil.datos.remoto.dto.PuntoDeSerieDto(dia.toString(), 1, "E01", 100, BigDecimal(9000 + i * 900 % 4000).setScale(2), emptyList())
    }
    return InicioUiState(
        cargando = false, nombre = "María Vargas", resumen = resumen, preciosCargando = false, serieDeLaSemana = semana, hoy = hoy,
        precios = mapOf(1 to listOf(FilaDePrecio("Regular", BigDecimal("17.33")), FilaDePrecio("Premium", BigDecimal("18.05")),
            FilaDePrecio("Diésel B5", BigDecimal("21.81")))),
    )
}

@Preview(showBackground = true, heightDp = 1100)
@Composable
private fun InicioPreview() {
    GrifoTheme { InicioContenido(ejemplo(), 15, {}, {}, {}, {}, {}, {}, {}, {}) }
}

@Preview(showBackground = true)
@Composable
private fun InicioErrorPreview() {
    GrifoTheme { InicioContenido(InicioUiState(cargando = false, error = ErrorCarga.SIN_CONEXION), 9, {}, {}, {}, {}, {}, {}, {}, {}) }
}

@Preview(showBackground = true, heightDp = 700)
@Composable
private fun InicioDatosViejosPreview() {
    GrifoTheme { InicioContenido(ejemplo().copy(error = ErrorCarga.SIN_CONEXION), 21, {}, {}, {}, {}, {}, {}, {}, {}) }
}

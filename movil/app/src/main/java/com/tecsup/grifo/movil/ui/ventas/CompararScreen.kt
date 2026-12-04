package com.tecsup.grifo.movil.ui.ventas

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.ui.componentes.BarraVertical
import com.tecsup.grifo.movil.ui.componentes.CargandoEnLista
import com.tecsup.grifo.movil.ui.componentes.FilaDeBarra
import com.tecsup.grifo.movil.ui.componentes.Formato
import com.tecsup.grifo.movil.ui.componentes.GraficoDeBarras
import com.tecsup.grifo.movil.ui.componentes.GraficoDeBarrasVerticales
import com.tecsup.grifo.movil.ui.componentes.MensajeDeEstado
import com.tecsup.grifo.movil.ui.componentes.SelectorSegmentado
import com.tecsup.grifo.movil.ui.componentes.TarjetaGrifo
import com.tecsup.grifo.movil.ui.componentes.Variacion
import com.tecsup.grifo.movil.ui.componentes.textoDeError
import com.tecsup.grifo.movil.ui.theme.Accion
import com.tecsup.grifo.movil.ui.theme.Divisor
import com.tecsup.grifo.movil.ui.theme.TextoSecundario
import com.tecsup.grifo.movil.ui.theme.TextoTenue
import java.math.BigDecimal
import java.time.YearMonth

/** Lo que la vista Comparar le pide al ViewModel. */
data class AccionesDeComparar(
    val elegirTipo: (TipoDeComparacion) -> Unit = {},
    val moverMesA: (Long) -> Unit = {},
    val moverMesB: (Long) -> Unit = {},
    val moverAnioA: (Int) -> Unit = {},
    val moverAnioB: (Int) -> Unit = {},
    val elegirRango: (Int) -> Unit = {},
    val elegirSedeDeAnios: (Int) -> Unit = {},
    val reintentar: () -> Unit = {},
    /** Envía la pregunta al chat de PetroIA y abre su pestaña. */
    val preguntarAPetroIA: (String) -> Unit = {},
)

private fun nombreDeMes(r: Resources, mes: YearMonth): String =
    r.getString(R.string.rotulo_mes, r.getStringArray(R.array.meses)[mes.monthValue - 1], mes.year)

/** Los selectores de Comparar, dentro del panel oscuro: qué comparar y sus dos meses, sus dos años o su rango. */
@Composable
fun SelectoresDeComparar(estado: CompararUiState, acciones: AccionesDeComparar) {
    val recursos = LocalContext.current.resources
    SelectorSegmentado(listOf(stringResource(R.string.comparar_meses), stringResource(R.string.comparar_anios), stringResource(R.string.comparar_sedes)),
        estado.tipo.ordinal, { acciones.elegirTipo(TipoDeComparacion.entries[it]) })
    when (estado.tipo) {
        TipoDeComparacion.MESES -> {
            Etiqueta(stringResource(R.string.comparar_mes_a))
            NavegadorDePeriodo(nombreDeMes(recursos, estado.mesA), estado.puedeAvanzarMesA, { acciones.moverMesA(-1) }, { acciones.moverMesA(1) })
            Etiqueta(stringResource(R.string.comparar_mes_b))
            NavegadorDePeriodo(nombreDeMes(recursos, estado.mesB), estado.puedeAvanzarMesB, { acciones.moverMesB(-1) }, { acciones.moverMesB(1) })
        }
        TipoDeComparacion.ANIOS -> {
            Etiqueta(stringResource(R.string.comparar_anio_a))
            NavegadorDePeriodo(estado.anioA.toString(), estado.puedeAvanzarAnioA, { acciones.moverAnioA(-1) }, { acciones.moverAnioA(1) })
            Etiqueta(stringResource(R.string.comparar_anio_b))
            NavegadorDePeriodo(estado.anioB.toString(), estado.puedeAvanzarAnioB, { acciones.moverAnioB(-1) }, { acciones.moverAnioB(1) })
            val sedes = estado.sedesDeAnios
            if (sedes.size > 1) {
                SelectorSegmentado(sedes.map { it.codigo }, sedes.indexOfFirst { it.id == estado.sedeDeAniosActiva }.coerceAtLeast(0),
                    { acciones.elegirSedeDeAnios(sedes[it].id) })
            }
        }
        TipoDeComparacion.SEDES -> SelectorSegmentado(CompararViewModel.RANGOS.map { stringResource(R.string.comparar_rango_corto, it) },
            CompararViewModel.RANGOS.indexOf(estado.rango).coerceAtLeast(0), { acciones.elegirRango(CompararViewModel.RANGOS[it]) })
    }
}

@Composable
private fun Etiqueta(texto: String) {
    Text(texto, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 4.dp))
}

/** El cuerpo de Comparar: cargando, «no disponible», error o la comparación elegida. */
fun LazyListScope.itemsDeComparar(estado: CompararUiState, acciones: AccionesDeComparar) {
    when {
        estado.noDisponible -> item(key = "comparar-estado") {
            MensajeDeEstado(stringResource(R.string.comparar_no_disponible), Modifier.fillMaxWidth(), stringResource(R.string.reintentar), acciones.reintentar)
        }
        estado.error != null && !estado.hayDatos -> item(key = "comparar-estado") {
            MensajeDeEstado(stringResource(textoDeError(estado.error)), Modifier.fillMaxWidth(), stringResource(R.string.reintentar), acciones.reintentar)
        }
        !estado.hayDatos -> item(key = "comparar-estado") { CargandoEnLista() }
        estado.tipo == TipoDeComparacion.MESES -> itemsDeMeses(estado)
        estado.tipo == TipoDeComparacion.ANIOS -> itemsDeAnios(estado)
        else -> itemsDeSedes(estado, acciones)
    }
}

private fun LazyListScope.itemsDeMeses(estado: CompararUiState) {
    val filas = estado.filasDeMeses
    val d = estado.datosDeMeses ?: return
    if (filas.isEmpty()) {
        item { MensajeDeEstado(stringResource(R.string.comparar_sin_sedes), Modifier.fillMaxWidth()) }
        return
    }
    filas.forEach { fila ->
        item(key = "mes-${fila.sedeId}") {
            val recursos = LocalContext.current.resources
            val mesA = nombreDeMes(recursos, d.mesA); val mesB = nombreDeMes(recursos, d.mesB)
            TarjetaGrifo(Modifier.fillMaxWidth()) {
                Text(fila.nombre, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.comparar_meses_titulo, mesB, mesA), color = TextoTenue, style = MaterialTheme.typography.bodySmall)
                val vs = stringResource(R.string.comparar_variacion_vs, mesA)
                val sinBase = stringResource(R.string.comparar_sin_base, mesA)
                FilaComparada(stringResource(R.string.comparar_total), fila.b?.total?.let { Formato.soles(it) } ?: "—",
                    fila.a?.total?.let { Formato.soles(it) } ?: "—", fila.variacionTotal, vs, sinBase)
                FilaComparada(stringResource(R.string.comparar_ventas), fila.b?.ventas?.toString() ?: "—",
                    fila.a?.ventas?.toString() ?: "—", fila.variacionVentas, vs, sinBase)
                FilaComparada(stringResource(R.string.comparar_ticket), fila.b?.ticketPromedio?.let { Formato.soles(it) } ?: "—",
                    fila.a?.ticketPromedio?.let { Formato.soles(it) } ?: "—", fila.variacionTicket, vs, sinBase)
            }
        }
    }
    item { Text(stringResource(R.string.comparar_nota_sin_suma), color = TextoTenue, style = MaterialTheme.typography.bodySmall) }
}

/** Una cifra del segundo período, la del primero y la variación entre ambas. */
@Composable
private fun FilaComparada(etiqueta: String, valorB: String, valorA: String, variacion: BigDecimal?, vs: String, sinBase: String) {
    HorizontalDivider(color = Divisor, modifier = Modifier.padding(vertical = 8.dp))
    Row(Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(etiqueta, color = TextoTenue, style = MaterialTheme.typography.labelSmall)
            Text(valorB, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold))
        }
        Column(Modifier.weight(1f)) {
            Text(valorA, color = TextoSecundario, style = MaterialTheme.typography.bodyMedium)
            if (variacion != null) Variacion(variacion, vs)
            else Text(sinBase, color = TextoSecundario, style = MaterialTheme.typography.labelMedium)
        }
    }
}

private fun LazyListScope.itemsDeAnios(estado: CompararUiState) {
    val barras = estado.barrasDeAnios
    val sede = estado.sedesDeAnios.firstOrNull { it.id == estado.sedeDeAniosActiva }
    if (barras == null || sede == null) {
        item { MensajeDeEstado(stringResource(R.string.comparar_sin_sedes), Modifier.fillMaxWidth()) }
        return
    }
    item(key = "anios-barras") {
        val recursos = LocalContext.current.resources
        val cortos = recursos.getStringArray(R.array.meses_cortos)
        val nombre = estado.totalesDeAnios.firstOrNull { it.sedeId == sede.id }?.nombre ?: sede.codigo
        TarjetaGrifo(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.comparar_por_mes, nombre), style = MaterialTheme.typography.titleMedium)
            val maximo = (barras.first.totales + barras.second.totales).maxOrNull() ?: BigDecimal.ZERO
            Text(stringResource(R.string.comparar_maximo, Formato.soles(maximo)), color = TextoTenue, style = MaterialTheme.typography.bodySmall)
            val series = listOf(barras.first, barras.second).joinToString("; ") { b ->
                recursos.getString(R.string.comparar_serie_anio, b.anio.toString(),
                    b.totales.withIndex().joinToString(", ") { (i, t) -> "${cortos[i]} ${Formato.soles(t)}" })
            }
            val descripcion = stringResource(R.string.comparar_por_mes_descripcion, nombre, series)
            listOf(barras.first, barras.second).forEachIndexed { i, b ->
                Text(b.anio.toString(), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
                val mejor = b.mejorMes
                // Una sola descripción (la de las dos series) en el primer gráfico; el segundo repite la de su año.
                GraficoDeBarrasVerticales(
                    b.totales.indices.map { m ->
                        BarraVertical(cortos[m].first().uppercase(), b.proporciones[m], resaltada = m == mejor,
                            textoDelValor = if (m == mejor) Formato.soles(b.totales[m]) else null)
                    },
                    if (i == 0) descripcion else recursos.getString(R.string.comparar_por_mes_descripcion, nombre,
                        recursos.getString(R.string.comparar_serie_anio, b.anio.toString(),
                            b.totales.withIndex().joinToString(", ") { (m, t) -> "${cortos[m]} ${Formato.soles(t)}" })),
                    Modifier.padding(top = 4.dp),
                )
            }
        }
    }
    item(key = "anios-totales") {
        val d = estado.datosDeAnios
        TarjetaGrifo(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.comparar_total_anio), style = MaterialTheme.typography.titleMedium)
            val vs = stringResource(R.string.comparar_variacion_vs, d?.anioA.toString())
            val sinBase = stringResource(R.string.comparar_sin_base, d?.anioA.toString())
            estado.totalesDeAnios.forEach { t ->
                HorizontalDivider(color = Divisor, modifier = Modifier.padding(vertical = 8.dp))
                Text(t.nombre, style = MaterialTheme.typography.titleSmall)
                Row(Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text(d?.anioB.toString(), color = TextoTenue, style = MaterialTheme.typography.labelSmall)
                        Text(t.b?.let { Formato.soles(it) } ?: "—", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(d?.anioA.toString(), color = TextoTenue, style = MaterialTheme.typography.labelSmall)
                        Text(t.a?.let { Formato.soles(it) } ?: "—", color = TextoSecundario, style = MaterialTheme.typography.bodyMedium)
                        if (t.variacion != null) Variacion(t.variacion, vs)
                        else Text(sinBase, color = TextoSecundario, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

private fun LazyListScope.itemsDeSedes(estado: CompararUiState, acciones: AccionesDeComparar) {
    val d = estado.datosDeSedes ?: return
    val ranking = estado.ranking
    item(key = "ranking") {
        val recursos = LocalContext.current.resources
        val rango = stringResource(R.string.comparar_ranking_rango, nombreDeMes(recursos, d.desde), nombreDeMes(recursos, d.hasta))
        TarjetaGrifo(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.comparar_ranking, stringResource(R.string.comparar_rango_meses, d.meses)), style = MaterialTheme.typography.titleMedium)
            Text(rango, color = TextoTenue, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 12.dp))
            if (ranking.isEmpty()) {
                Text(stringResource(R.string.comparar_sin_sedes), color = TextoSecundario)
            } else {
                val filas = ranking.mapIndexed { i, p ->
                    FilaDeBarra("${i + 1}. ${p.nombre}", Formato.soles(p.total), p.proporcion, if (i == 0) Accion else Color(0xFF93C5FD))
                }
                GraficoDeBarras(filas, stringResource(R.string.comparar_ranking_descripcion,
                    ranking.mapIndexed { i, p -> "${i + 1}. ${p.nombre} ${Formato.soles(p.total)}" }.joinToString("; ")))
                Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ranking.forEach { p ->
                        Text(stringResource(R.string.comparar_ranking_fila, p.codigo, p.ventas.toInt(), p.ticketPromedio?.let { Formato.soles(it) } ?: "—"),
                            color = TextoSecundario, style = MaterialTheme.typography.bodySmall)
                    }
                }
                estado.masYMenos?.let { (mas, menos) ->
                    Text(stringResource(R.string.comparar_mas_vendio, mas.nombre, Formato.soles(mas.total)),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold), modifier = Modifier.padding(top = 12.dp))
                    Text(stringResource(R.string.comparar_menos_vendio, menos.nombre, Formato.soles(menos.total)),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold))
                }
            }
        }
    }
    item(key = "preguntar") {
        val pregunta = stringResource(R.string.comparar_pregunta, d.meses)
        Button(onClick = { acciones.preguntarAPetroIA(pregunta) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.comparar_preguntar))
        }
    }
}

package com.tecsup.grifo.movil.ui.componentes

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tecsup.grifo.movil.ui.theme.Accion
import com.tecsup.grifo.movil.ui.theme.Divisor
import com.tecsup.grifo.movil.ui.theme.GrifoTheme
import com.tecsup.grifo.movil.ui.theme.TextoSecundario
import com.tecsup.grifo.movil.ui.theme.TextoTenue
import com.tecsup.grifo.movil.ui.theme.Exito
import com.tecsup.grifo.movil.ui.theme.Baja

/** Una barra horizontal: etiqueta, texto del valor (ya formateado) y proporción 0..1 solo para el ancho dibujado. */
data class FilaDeBarra(val etiqueta: String, val valor: String, val proporcion: Float, val color: Color = Accion)

/** Barras horizontales con su cifra escrita; el conjunto lleva una descripción con todas las cifras para TalkBack. */
@Composable
fun GraficoDeBarras(filas: List<FilaDeBarra>, descripcion: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = descripcion },
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        filas.forEach { fila ->
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(fila.etiqueta, style = MaterialTheme.typography.titleSmall)
                    Text(fila.valor, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }
                Canvas(Modifier.fillMaxWidth().padding(top = 5.dp).height(12.dp)) {
                    val radio = CornerRadius(size.height / 2)
                    drawRoundRect(Divisor, size = size, cornerRadius = radio)
                    val ancho = size.width * fila.proporcion.coerceIn(0f, 1f)
                    if (ancho > 0f) drawRoundRect(fila.color, size = Size(maxOf(ancho, size.height), size.height), cornerRadius = radio)
                }
            }
        }
    }
}

/** Un precio que rige desde un instante (milisegundos desde 1970). */
data class PuntoDeEscalon(val instanteMs: Long, val valor: Float)

/** Marca sobre un cambio: ▲ 0.14 o ▼ 0.23, ya con su texto. */
data class MarcaDeEscalon(val instanteMs: Long, val valor: Float, val texto: String, val sube: Boolean)

/**
 * Los vértices del trazo escalonado en coordenadas 0..1 (y = 0 es arriba): el precio se mantiene hasta el
 * siguiente cambio y luego salta. Un punto anterior a desdeMs se toma como el precio con que empieza la ventana.
 */
fun trazoDeEscalones(puntos: List<PuntoDeEscalon>, desdeMs: Long, hastaMs: Long, minimo: Float, maximo: Float): List<Pair<Float, Float>> {
    if (puntos.isEmpty() || hastaMs <= desdeMs) return emptyList()
    val rango = (maximo - minimo).takeIf { it > 0f } ?: 1f
    fun x(t: Long) = ((t - desdeMs).toFloat() / (hastaMs - desdeMs)).coerceIn(0f, 1f)
    fun y(v: Float) = 1f - (v - minimo) / rango
    val ordenados = puntos.sortedBy { it.instanteMs }
    val vertices = mutableListOf(0f to y(ordenados.first().valor))
    var anterior = ordenados.first().valor
    ordenados.drop(1).forEach { punto ->
        val xp = x(punto.instanteMs)
        vertices += xp to y(anterior)
        vertices += xp to y(punto.valor)
        anterior = punto.valor
    }
    vertices += 1f to y(anterior)
    return vertices
}

/** Precio en escalones con marcas ▲ ▼ en cada cambio. etiquetaMin/Max rotulan el eje; descripcion lleva las cifras. */
@Composable
fun GraficoDeEscalones(
    puntos: List<PuntoDeEscalon>,
    marcas: List<MarcaDeEscalon>,
    desdeMs: Long,
    hastaMs: Long,
    minimo: Float,
    maximo: Float,
    etiquetaMinimo: String,
    etiquetaMaximo: String,
    etiquetaDesde: String,
    etiquetaHasta: String,
    descripcion: String,
    modifier: Modifier = Modifier,
) {
    val medidor = rememberTextMeasurer()
    val estiloEje = TextStyle(fontSize = 10.sp, color = TextoTenue)
    val estiloMarca = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold)
    Canvas(modifier.fillMaxWidth().height(170.dp).semantics { contentDescription = descripcion }) {
        val izq = 8.dp.toPx(); val der = size.width - 8.dp.toPx()
        val arriba = 22.dp.toPx(); val abajo = size.height - 26.dp.toPx()
        val ancho = der - izq; val alto = abajo - arriba
        for (i in 0..2) {
            val yy = arriba + alto * i / 2f
            drawLine(Divisor, Offset(izq, yy), Offset(der, yy), 1.dp.toPx())
        }
        drawText(medidor, etiquetaMaximo, Offset(izq + 2.dp.toPx(), arriba - 16.dp.toPx()), estiloEje)
        drawText(medidor, etiquetaMinimo, Offset(izq + 2.dp.toPx(), abajo - 14.dp.toPx()), estiloEje)
        drawText(medidor, etiquetaDesde, Offset(izq, size.height - 16.dp.toPx()), estiloEje)
        val hasta = medidor.measure(etiquetaHasta, estiloEje)
        drawText(hasta, topLeft = Offset(der - hasta.size.width, size.height - 16.dp.toPx()))
        val vertices = trazoDeEscalones(puntos, desdeMs, hastaMs, minimo, maximo)
        if (vertices.isNotEmpty()) {
            val camino = Path()
            vertices.forEachIndexed { i, (vx, vy) ->
                val p = Offset(izq + ancho * vx, arriba + alto * vy)
                if (i == 0) camino.moveTo(p.x, p.y) else camino.lineTo(p.x, p.y)
            }
            drawPath(camino, Accion, style = Stroke(3.dp.toPx(), join = StrokeJoin.Round))
        }
        val rango = (maximo - minimo).takeIf { it > 0f } ?: 1f
        marcas.forEach { marca ->
            val mx = izq + ancho * ((marca.instanteMs - desdeMs).toFloat() / (hastaMs - desdeMs)).coerceIn(0f, 1f)
            val my = arriba + alto * (1f - (marca.valor - minimo) / rango)
            val color = if (marca.sube) Exito else Baja
            drawCircle(color, 4.5.dp.toPx(), Offset(mx, my))
            val texto = medidor.measure(marca.texto, estiloMarca.copy(color = color))
            val xt = (mx + 6.dp.toPx()).coerceAtMost(der - texto.size.width)
            val yt = if (marca.sube) my - 18.dp.toPx() else my + 4.dp.toPx()
            drawText(texto, topLeft = Offset(xt, yt))
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun GraficosPreview() {
    GrifoTheme {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            GraficoDeBarras(
                listOf(FilaDeBarra("E01 Principal", "S/ 9,420.00", 1f), FilaDeBarra("E02 Norte", "S/ 6,820.00", 0.72f, TextoSecundario)),
                "Ventas de hoy: E01 Principal S/ 9,420.00; E02 Norte S/ 6,820.00.",
            )
            val dia = 86_400_000L
            GraficoDeEscalones(
                puntos = listOf(PuntoDeEscalon(0, 16.98f), PuntoDeEscalon(7 * dia, 17.12f), PuntoDeEscalon(14 * dia, 16.89f), PuntoDeEscalon(25 * dia, 17.33f)),
                marcas = listOf(MarcaDeEscalon(7 * dia, 17.12f, "▲ 0.14", true), MarcaDeEscalon(14 * dia, 16.89f, "▼ 0.23", false)),
                desdeMs = 0, hastaMs = 30 * dia, minimo = 16.6f, maximo = 17.4f,
                etiquetaMinimo = "16.60", etiquetaMaximo = "17.40", etiquetaDesde = "26 oct", etiquetaHasta = "25 nov",
                descripcion = "Precio en 30 días: 16.98, sube a 17.12, baja a 16.89 y sube a 17.33.",
            )
        }
    }
}

/** Un tramo de la barra apilada: su proporción 0..1 (solo para el ancho) y su color. */
data class TramoApilado(val proporcion: Float, val color: Color)

/** Barra horizontal dividida en tramos, con un pequeño espacio entre ellos; la leyenda con cifras va aparte. */
@Composable
fun GraficoApilado(tramos: List<TramoApilado>, descripcion: String, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(18.dp).semantics { contentDescription = descripcion }) {
        val hueco = 2.dp.toPx()
        val libre = size.width - hueco * (tramos.size - 1).coerceAtLeast(0)
        var x = 0f
        tramos.forEach { tramo ->
            val ancho = libre * tramo.proporcion
            if (ancho > 0f) drawRoundRect(tramo.color, Offset(x, 0f), Size(ancho, size.height), CornerRadius(size.height / 2))
            x += ancho + hueco
        }
    }
}

/** Una barra vertical: su rótulo del eje, su proporción 0..1 (solo la altura dibujada) y si es la resaltada (hoy). */
data class BarraVertical(val etiqueta: String, val proporcion: Float, val resaltada: Boolean, val textoDelValor: String? = null)

/**
 * Barras verticales por día. La resaltada va en azul de acción, en negrita y con su cifra escrita encima; las demás, en
 * azul suave. La descripción lleva las cifras de todos los días para TalkBack.
 */
@Composable
fun GraficoDeBarrasVerticales(barras: List<BarraVertical>, descripcion: String, modifier: Modifier = Modifier) {
    val medidor = rememberTextMeasurer()
    val estiloEje = TextStyle(fontSize = 11.sp, color = TextoTenue)
    val estiloResaltado = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = com.tecsup.grifo.movil.ui.theme.Tinta)
    Canvas(modifier.fillMaxWidth().height(140.dp).semantics { contentDescription = descripcion }) {
        if (barras.isEmpty()) return@Canvas
        val hueco = 8.dp.toPx()
        val ancho = (size.width - hueco * (barras.size - 1)) / barras.size
        val arriba = 20.dp.toPx(); val abajo = size.height - 20.dp.toPx()
        barras.forEachIndexed { i, barra ->
            val x = i * (ancho + hueco)
            val alto = (abajo - arriba) * barra.proporcion.coerceIn(0f, 1f)
            val color = if (barra.resaltada) Accion else Color(0xFF93C5FD)
            if (alto > 0f) drawRoundRect(color, Offset(x, abajo - alto), Size(ancho, alto), CornerRadius(6.dp.toPx()))
            val rotulo = medidor.measure(barra.etiqueta, if (barra.resaltada) estiloResaltado else estiloEje)
            drawText(rotulo, topLeft = Offset(x + (ancho - rotulo.size.width) / 2, size.height - 16.dp.toPx()))
            barra.textoDelValor?.let { texto ->
                val t = medidor.measure(texto, estiloResaltado)
                val tx = (x + (ancho - t.size.width) / 2).coerceIn(0f, size.width - t.size.width)
                drawText(t, topLeft = Offset(tx, abajo - alto - 18.dp.toPx()))
            }
        }
    }
}

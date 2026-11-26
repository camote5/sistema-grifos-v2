package com.tecsup.grifo.movil.ui.componentes

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tecsup.grifo.movil.ui.theme.Accion
import com.tecsup.grifo.movil.ui.theme.Divisor
import com.tecsup.grifo.movil.ui.theme.GrifoTheme
import com.tecsup.grifo.movil.ui.theme.TextoTenue

/**
 * Una línea del gráfico: un valor 0..1 por día (solo para la altura dibujada), su color y su trazo. estilo distingue las
 * líneas sin depender del color: 0 continua, 1 discontinua, 2 de puntos, 3 raya y punto.
 */
data class LineaDeGrafico(
    val nombre: String,
    val proporciones: List<Float>,
    val color: Color = Accion,
    val estilo: Int = 0,
    /** El último punto es de un día que aún no termina (hoy): se dibuja hueco. */
    val ultimoEnCurso: Boolean = false,
)

/** Los vértices de una línea en coordenadas 0..1 (y = 0 es arriba): un punto por valor, repartidos de punta a punta. */
fun puntosDeLinea(proporciones: List<Float>): List<Pair<Float, Float>> {
    if (proporciones.isEmpty()) return emptyList()
    val ultimo = proporciones.lastIndex
    return proporciones.mapIndexed { i, valor ->
        val x = if (ultimo == 0) 0.5f else i.toFloat() / ultimo
        x to 1f - (if (valor.isNaN()) 0f else valor.coerceIn(0f, 1f))
    }
}

private fun efectoDeTrazo(estilo: Int, escala: Float): PathEffect? = when (estilo % 4) {
    1 -> PathEffect.dashPathEffect(floatArrayOf(6f * escala, 4f * escala))
    2 -> PathEffect.dashPathEffect(floatArrayOf(1f * escala, 5f * escala))
    3 -> PathEffect.dashPathEffect(floatArrayOf(8f * escala, 4f * escala, 2f * escala, 4f * escala))
    else -> null
}

/**
 * Ventas por día, una línea por sede. El eje dice el máximo (arriba) y el primer y el último día; la descripción para
 * TalkBack lleva todas las cifras. Con un solo día cada línea es un punto.
 */
@Composable
fun GraficoDeLineas(
    lineas: List<LineaDeGrafico>,
    etiquetaMaximo: String,
    etiquetaDesde: String,
    etiquetaHasta: String,
    descripcion: String,
    modifier: Modifier = Modifier,
) {
    val medidor = rememberTextMeasurer()
    val estiloEje = TextStyle(fontSize = 10.sp, color = TextoTenue)
    Canvas(modifier.fillMaxWidth().height(180.dp).semantics { contentDescription = descripcion }) {
        val izq = 8.dp.toPx(); val der = size.width - 8.dp.toPx()
        val arriba = 22.dp.toPx(); val abajo = size.height - 26.dp.toPx()
        val ancho = der - izq; val alto = abajo - arriba
        for (i in 0..2) {
            val y = arriba + alto * i / 2f
            drawLine(Divisor, Offset(izq, y), Offset(der, y), 1.dp.toPx())
        }
        drawText(medidor, etiquetaMaximo, Offset(izq + 2.dp.toPx(), arriba - 18.dp.toPx()), estiloEje)
        drawText(medidor, etiquetaDesde, Offset(izq, size.height - 16.dp.toPx()), estiloEje)
        val hasta = medidor.measure(etiquetaHasta, estiloEje)
        drawText(hasta, topLeft = Offset(der - hasta.size.width, size.height - 16.dp.toPx()))
        lineas.forEach { linea ->
            val puntos = puntosDeLinea(linea.proporciones).map { (x, y) -> Offset(izq + ancho * x, arriba + alto * y) }
            if (puntos.size == 1) {
                drawCircle(linea.color, 5.dp.toPx(), puntos.single())
            } else if (puntos.size > 1) {
                val camino = Path().apply { puntos.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
                drawPath(camino, linea.color, style = Stroke(3.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round,
                    pathEffect = efectoDeTrazo(linea.estilo, density)))
                if (linea.ultimoEnCurso) {
                    drawCircle(Color.White, 5.dp.toPx(), puntos.last())
                    drawCircle(linea.color, 5.dp.toPx(), puntos.last(), style = Stroke(2.dp.toPx()))
                }
            }
        }
    }
}

/** La muestra de una línea (con su trazo) junto a su nombre: la leyenda del gráfico. */
@Composable
fun LeyendaDeLinea(linea: LineaDeGrafico, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.width(24.dp).height(10.dp)) {
            drawMuestra(linea)
        }
        Text(linea.nombre, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.bodySmall)
    }
}

private fun DrawScope.drawMuestra(linea: LineaDeGrafico) {
    drawLine(linea.color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 3.dp.toPx(),
        pathEffect = efectoDeTrazo(linea.estilo, density))
}

@Preview(showBackground = true)
@Composable
private fun GraficoDeLineasPreview() {
    GrifoTheme {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val e01 = LineaDeGrafico("E01 Principal", listOf(0.5f, 0.55f, 0.45f, 0.4f, 0.8f, 1f, 0.7f), Accion, 0)
            val e02 = LineaDeGrafico("E02 Norte", listOf(0.3f, 0.35f, 0.25f, 0.3f, 0.5f, 0.6f, 0.4f), Color(0xFFC2410C), 1)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { LeyendaDeLinea(e01); LeyendaDeLinea(e02) }
            GraficoDeLineas(listOf(e01, e02), "S/ 1,200.00", "23 nov", "29 nov",
                "Ventas por día del 23 nov al 29 nov. E01 Principal sube hacia el sábado; E02 Norte, también.", Modifier.fillMaxWidth())
        }
    }
}

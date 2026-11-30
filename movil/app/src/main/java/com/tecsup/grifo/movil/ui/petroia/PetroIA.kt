package com.tecsup.grifo.movil.ui.petroia

import android.provider.Settings
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.InfiniteTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tecsup.grifo.movil.navegacion.Gesto
import com.tecsup.grifo.movil.ui.theme.GrifoTheme

// Colores del apéndice A del diseño de PetroIA (prototipo aprobado, petroia-prototipo.dc.html).
internal val CUERPO = Color(0xFF1E2A3A)
private val BRILLO = Color(0xFF5F7FB0)
private val OJO = Color(0xFFFFFFFF)
private val PUPILA = Color(0xFF0B1220)
private val MEJILLA = Color(0xFFFB7185)
private val PIES = Color(0xFF141D2B)
internal val ACENTO = Color(0xFF1D4ED8)
private val ALERTA = Color(0xFFF59E0B)
internal val CONTADOR = Color(0xFFDC2626)

private const val GOTA = "M110 14 C110 14 40 104 40 158 a70 70 0 0 0 140 0 C180 104 110 14 110 14 Z"

/**
 * Qué parte del dibujo (caja de 220 × 250) se muestra. FIGURA: entera, con brazos y pies, para dibujarlo grande. GOTA:
 * solo la gota (el encuadre de la burbuja del prototipo), para que la cara se lea a 56 dp.
 */
enum class Encuadre(val x: Float, val y: Float, val ancho: Float, val alto: Float) {
    FIGURA(0f, 0f, 220f, 250f),
    GOTA(30f, 4f, 160f, 236f);

    /** Para `Modifier.aspectRatio`: ancho entre alto. */
    val proporcion: Float get() = ancho / alto
}

/** La escala de duración de las animaciones del sistema: con 0 (animaciones desactivadas) PetroIA no se mueve. */
@Composable
fun animacionesDelSistema(): Boolean {
    val contexto = LocalContext.current
    // Se vuelve a leer al volver a la app: el ajuste se cambia fuera de ella.
    val estado by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    return remember(contexto, estado) {
        val escala = runCatching {
            Settings.Global.getFloat(contexto.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
        animacionesActivas(escala)
    }
}

/**
 * PetroIA, la gota de petróleo que da la cara por el asistente: el dibujo del prototipo aprobado con sus cuatro gestos y
 * sus movimientos (flota 3,2 s y saluda 2,8 s tranquilo; parpadea cada 4 s; tiembla 1,8 s en alerta; da un doble brinco
 * de 2 s contento; se mece 3,6 s con puntos en secuencia pensando). Sin `animar` queda quieto. Es decorativo: lo nombra
 * quien lo usa. En la gota la señal «!» va arriba a la izquierda, para que el contador de la burbuja nunca la tape.
 */
@Composable
fun PetroIA(
    gesto: Gesto,
    modifier: Modifier = Modifier,
    encuadre: Encuadre = Encuadre.FIGURA,
    animar: Boolean = animacionesDelSistema(),
    colorDeLosPuntos: Color = ACENTO,
) {
    val rutas = remember { Rutas() }
    val m = movimientos(gesto, animar, conBrazo = encuadre == Encuadre.FIGURA)
    Canvas(
        modifier.graphicsLayer {
            translationX = m.dx().dp.toPx()
            translationY = m.dy().dp.toPx()
            rotationZ = m.giro()
            // Se mece sobre su base (50 % 90 %); los demás giros, sobre su centro.
            transformOrigin = if (gesto == Gesto.PENSANDO) TransformOrigin(0.5f, 0.9f) else TransformOrigin.Center
        },
    ) {
        val escala = minOf(size.width / encuadre.ancho, size.height / encuadre.alto)
        withTransform({
            translate((size.width - encuadre.ancho * escala) / 2f, (size.height - encuadre.alto * escala) / 2f)
            scale(escala, escala, pivot = Offset.Zero)
            translate(-encuadre.x, -encuadre.y)
        }) {
            if (encuadre == Encuadre.FIGURA) {
                // El brazo izquierdo saluda cuando está tranquilo; el derecho descansa.
                rotate(m.brazo(), pivot = Offset(40f, 168f)) {
                    drawPath(rutas.brazo, CUERPO, style = trazo(11f))
                    drawCircle(CUERPO, 9f, Offset(18f, 112f))
                }
                drawPath(rutas.brazoDerecho, CUERPO, style = trazo(11f))
                drawCircle(CUERPO, 9f, Offset(200f, 209f))
                drawOval(PIES, Offset(73f, 224f), androidx.compose.ui.geometry.Size(34f, 16f))
                drawOval(PIES, Offset(113f, 224f), androidx.compose.ui.geometry.Size(34f, 16f))
            }
            drawPath(rutas.gota, CUERPO)
            drawPath(rutas.brillo, BRILLO, alpha = 0.75f, style = trazo(8f))
            cara(gesto, rutas, m, colorDeLosPuntos, senal = if (encuadre == Encuadre.GOTA) Offset(56f, 60f) else Offset(164f, 74f))
        }
    }
}

private fun trazo(ancho: Float) = Stroke(width = ancho, cap = StrokeCap.Round)

private fun ruta(d: String): Path = PathParser().parsePathString(d).toPath()

/** Las figuras del prototipo, en las coordenadas de la caja de 220 × 250. */
private class Rutas {
    val gota = ruta(GOTA)
    val brillo = ruta("M82 92 C68 112 58 134 56 154")
    val brazo = ruta("M40 168 C16 158 8 134 18 116")
    val brazoDerecho = ruta("M180 176 C198 180 204 194 200 206")
    val bocaTranquila = ruta("M88 190 Q110 212 132 190")
    val ojoContentoIzq = ruta("M70 162 Q86 144 102 162")
    val ojoContentoDer = ruta("M118 162 Q134 144 150 162")
    val bocaContenta = ruta("M86 184 Q110 216 134 184 Z")
}

private fun DrawScope.ovalo(color: Color, cx: Float, cy: Float, rx: Float, ry: Float, alpha: Float = 1f) =
    drawOval(color, Offset(cx - rx, cy - ry), androidx.compose.ui.geometry.Size(rx * 2, ry * 2), alpha = alpha)

private fun DrawScope.linea(x1: Float, y1: Float, x2: Float, y2: Float, color: Color = OJO) =
    drawLine(color, Offset(x1, y1), Offset(x2, y2), strokeWidth = 5f, cap = StrokeCap.Round)

/** La cara de cada gesto: ojos, mejillas, boca y lo que lo acompaña (la señal de alerta, los puntos al pensar). */
private fun DrawScope.cara(gesto: Gesto, rutas: Rutas, m: Movimientos, colorDeLosPuntos: Color, senal: Offset) {
    when (gesto) {
        Gesto.ALERTA -> {
            linea(68f, 132f, 98f, 138f)
            linea(152f, 132f, 122f, 138f)
            drawCircle(OJO, 19f, Offset(86f, 162f))
            drawCircle(OJO, 19f, Offset(134f, 162f))
            drawCircle(PUPILA, 8f, Offset(86f, 163f))
            drawCircle(PUPILA, 8f, Offset(134f, 163f))
            drawCircle(OJO, 2.8f, Offset(89f, 159f))
            drawCircle(OJO, 2.8f, Offset(137f, 159f))
            ovalo(OJO, 110f, 198f, 9f, 10f)
            // La señal, latiendo sobre su centro: arriba a la derecha en la figura entera, como el prototipo, y arriba a
            // la izquierda en la gota de la burbuja, donde el contador rojo la taparía.
            scale(m.senal(), pivot = senal) {
                drawCircle(ALERTA, 20f, senal)
                linea(senal.x, senal.y - 12f, senal.x, senal.y + 4f, CUERPO)
                drawCircle(CUERPO, 3f, Offset(senal.x, senal.y + 12f))
            }
        }
        Gesto.CONTENTO -> {
            drawPath(rutas.ojoContentoIzq, OJO, style = trazo(6f))
            drawPath(rutas.ojoContentoDer, OJO, style = trazo(6f))
            ovalo(MEJILLA, 64f, 182f, 11f, 7f, alpha = 0.65f)
            ovalo(MEJILLA, 156f, 182f, 11f, 7f, alpha = 0.65f)
            drawPath(rutas.bocaContenta, OJO)
        }
        Gesto.PENSANDO -> {
            scale(1f, m.ojos(), pivot = Offset(110f, 158f)) {
                drawCircle(OJO, 18f, Offset(86f, 158f))
                drawCircle(OJO, 18f, Offset(134f, 158f))
                drawCircle(PUPILA, 9f, Offset(92f, 150f))
                drawCircle(PUPILA, 9f, Offset(140f, 150f))
                drawCircle(OJO, 3f, Offset(95f, 146f))
                drawCircle(OJO, 3f, Offset(143f, 146f))
            }
            ovalo(MEJILLA, 66f, 184f, 10f, 6f, alpha = 0.55f)
            ovalo(MEJILLA, 154f, 184f, 10f, 6f, alpha = 0.55f)
            linea(96f, 196f, 122f, 192f)
            drawCircle(colorDeLosPuntos, 6f, Offset(150f, 60f), alpha = m.puntos[0]())
            drawCircle(colorDeLosPuntos, 6f, Offset(168f, 48f), alpha = m.puntos[1]())
            drawCircle(colorDeLosPuntos, 6f, Offset(186f, 36f), alpha = m.puntos[2]())
        }
        Gesto.TRANQUILO -> {
            scale(1f, m.ojos(), pivot = Offset(110f, 158f)) {
                drawCircle(OJO, 18f, Offset(86f, 158f))
                drawCircle(OJO, 18f, Offset(134f, 158f))
                drawCircle(PUPILA, 9.5f, Offset(89f, 160f))
                drawCircle(PUPILA, 9.5f, Offset(131f, 160f))
                drawCircle(OJO, 3.2f, Offset(93f, 155f))
                drawCircle(OJO, 3.2f, Offset(135f, 155f))
            }
            ovalo(MEJILLA, 66f, 184f, 10f, 6f, alpha = 0.55f)
            ovalo(MEJILLA, 154f, 184f, 10f, 6f, alpha = 0.55f)
            drawPath(rutas.bocaTranquila, OJO, style = trazo(5f))
        }
    }
}

/** Los valores de cada movimiento, leídos al dibujar (no recomponen). Quieto: todo en reposo y los puntos encendidos. */
private class Movimientos(
    val dx: () -> Float = { 0f },
    val dy: () -> Float = { 0f },
    val giro: () -> Float = { 0f },
    val brazo: () -> Float = { 0f },
    val ojos: () -> Float = { 1f },
    val senal: () -> Float = { 1f },
    val puntos: List<() -> Float> = List(3) { { 1f } },
)

private val QUIETO = Movimientos()

/** Una animación sin fin con los fotogramas clave del prototipo (milisegundo a valor), con su desfase inicial. */
@Composable
private fun InfiniteTransition.claves(duracion: Int, vararg claves: Pair<Int, Float>, desfase: Int = 0, suave: Boolean = true) =
    animateFloat(
        initialValue = claves.first().second,
        targetValue = claves.last().second,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = duracion
                claves.forEach { (ms, valor) -> valor at ms using (if (suave) EaseInOut else LinearEasing) }
            },
            initialStartOffset = StartOffset(desfase),
        ),
        label = "petroia",
    )

@Composable
private fun movimientos(gesto: Gesto, animar: Boolean, conBrazo: Boolean): Movimientos {
    if (!animar) return QUIETO
    val t = rememberInfiniteTransition(label = "petroia")
    return when (gesto) {
        Gesto.TRANQUILO -> {
            val dy = t.claves(3200, 0 to 0f, 1600 to -5f, 3200 to 0f)
            val ojos = t.claves(4000, 0 to 1f, 3680 to 1f, 3840 to 0.1f, 4000 to 1f)
            val brazo = if (conBrazo) t.claves(2800, 0 to 0f, 1680 to 0f, 1960 to -16f, 2240 to 8f, 2520 to -12f, 2800 to 0f) else null
            Movimientos(dy = { dy.value }, ojos = { ojos.value }, brazo = { brazo?.value ?: 0f })
        }
        Gesto.ALERTA -> {
            val dy = t.claves(1800, 0 to 0f, 1224 to 0f, 1314 to -7f, 1404 to 0f, 1800 to 0f)
            val dx = t.claves(1800, 0 to 0f, 1314 to 0f, 1404 to -4f, 1494 to 4f, 1584 to -3f, 1674 to 2f, 1800 to 0f)
            val senal = t.claves(900, 0 to 1f, 450 to 1.18f, 900 to 1f)
            Movimientos(dx = { dx.value }, dy = { dy.value }, senal = { senal.value })
        }
        Gesto.CONTENTO -> {
            val dy = t.claves(2000, 0 to 0f, 1100 to 0f, 1300 to -10f, 1500 to 0f, 1700 to -6f, 2000 to 0f)
            val giro = t.claves(2000, 0 to 0f, 1100 to 0f, 1300 to -5f, 1500 to 0f, 1700 to 5f, 2000 to 0f)
            Movimientos(dy = { dy.value }, giro = { giro.value })
        }
        Gesto.PENSANDO -> {
            val giro = t.claves(3600, 0 to -3f, 1800 to 3f, 3600 to -3f)
            val ojos = t.claves(4000, 0 to 1f, 3680 to 1f, 3840 to 0.1f, 4000 to 1f)
            val puntos = listOf(0, 200, 400).map { desfase -> t.claves(1400, 0 to 0.2f, 560 to 1f, 1400 to 0.2f, desfase = desfase, suave = false) }
            Movimientos(giro = { giro.value }, ojos = { ojos.value }, puntos = puntos.map { p -> { p.value } })
        }
    }
}

@Preview(showBackground = true, widthDp = 420)
@Composable
private fun VistaPreviaGestos() {
    GrifoTheme {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            PetroIA(Gesto.TRANQUILO, Modifier.height(160.dp).aspectRatio(Encuadre.FIGURA.proporcion), animar = false)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Gesto.entries.forEach { gesto ->
                    Column {
                        PetroIA(gesto, Modifier.height(112.dp).aspectRatio(Encuadre.GOTA.proporcion), Encuadre.GOTA, animar = false)
                        Text(gesto.name)
                    }
                }
            }
        }
    }
}

package com.tecsup.grifo.movil.ui.componentes

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Íconos de trazo del prototipo (mismos trazos SVG), para no sumar la librería de íconos extendida. */
object IconosGrifo {
    private fun trazo(nombre: String, vararg trazos: String): ImageVector {
        val icono = ImageVector.Builder(nombre, 24.dp, 24.dp, 24f, 24f)
        trazos.forEach { d ->
            icono.addPath(PathParser().parsePathString(d).toNodes(), stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        }
        return icono.build()
    }

    val Inicio by lazy { trazo("Inicio", "M3 11 12 3l9 8", "M5 10v10h14V10") }
    val Ventas by lazy { trazo("Ventas", "M4 20V10", "M10 20V4", "M16 20v-7", "M22 20H2") }
    val Precios by lazy { trazo("Precios", "M3 17l6-6 4 4 8-8", "M15 7h6v6") }
    val Emergencia by lazy { trazo("Emergencia", "M12 3 2 20h20L12 3z", "M12 10v4", "M12 17h.01") }
    val Asistente by lazy { trazo("Asistente", "M21 12a8 8 0 0 1-11.5 7.2L4 20l1-4.6A8 8 0 1 1 21 12z") }
    val Campana by lazy { trazo("Campana", "M6 8a6 6 0 0 1 12 0c0 7 3 8 3 8H3s3-1 3-8", "M10 20a2 2 0 0 0 4 0") }
    val Perfil by lazy { trazo("Perfil", "M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2", "M12 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8z") }
}

package com.tecsup.grifo.movil.ui.componentes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.tecsup.grifo.movil.ui.theme.Divisor

/** Barra de nivel de un tanque: porcentaje 0..1 solo para el ancho dibujado; la cifra va escrita aparte. */
@Composable
fun BarraDeNivel(porcentaje: Float, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(Divisor)) {
        Box(Modifier.fillMaxWidth(porcentaje.coerceIn(0f, 1f)).height(8.dp).clip(RoundedCornerShape(50)).background(color))
    }
}

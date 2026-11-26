package com.tecsup.grifo.movil.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Cifras tabulares: los montos alinean sus decimales y no "bailan" al actualizarse cada 10 s. */
private fun TextStyle.tabular() = copy(fontFeatureSettings = "tnum")

private val Base = Typography()

val Typography = Typography(
    headlineMedium = Base.headlineMedium.copy(fontWeight = FontWeight.ExtraBold, fontSize = 24.sp, lineHeight = 30.sp).tabular(),
    titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, lineHeight = 28.sp).tabular(),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, lineHeight = 22.sp).tabular(),
    titleSmall = Base.titleSmall.copy(fontWeight = FontWeight.Bold, fontSize = 15.sp).tabular(),
    bodyLarge = Base.bodyLarge.copy(fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.sp).tabular(),
    bodyMedium = Base.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp).tabular(),
    bodySmall = Base.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.sp).tabular(),
    labelLarge = Base.labelLarge.copy(fontWeight = FontWeight.Bold, fontSize = 15.sp).tabular(),
    labelMedium = Base.labelMedium.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp).tabular(),
    labelSmall = Base.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 11.sp).tabular(),
)

/** Cifra grande de un indicador: Ventas, Total del día. */
val CifraGrande = TextStyle(fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, lineHeight = 28.sp, fontFeatureSettings = "tnum")

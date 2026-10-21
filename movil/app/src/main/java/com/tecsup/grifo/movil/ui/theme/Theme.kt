package com.tecsup.grifo.movil.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Tema claro del prototipo: fondo blanco, azul para la acción y tarjetas grises. */
private val Esquema = lightColorScheme(
    primary = Azul,
    onPrimary = Color.White,
    primaryContainer = AzulSuave,
    onPrimaryContainer = Azul,
    secondary = Tinta,
    onSecondary = Color.White,
    background = Color.White,
    onBackground = Texto,
    surface = Color.White,
    onSurface = Texto,
    surfaceVariant = Gris,
    onSurfaceVariant = Suave,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Gris,
    outline = Borde,
    outlineVariant = Borde,
    error = Rojo,
)

@Composable
fun GrifoTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Esquema, typography = Typography, content = content)
}

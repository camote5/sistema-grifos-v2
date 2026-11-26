package com.tecsup.grifo.movil.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Tema claro del prototipo: fondo gris azulado, tarjetas blancas con borde, azul para la acción. */
private val Esquema = lightColorScheme(
    primary = Accion,
    onPrimary = Color.White,
    primaryContainer = AccionSuave,
    onPrimaryContainer = AccionSobreSuave,
    secondary = Tinta,
    onSecondary = Color.White,
    background = Fondo,
    onBackground = Tinta,
    surface = Tarjeta,
    onSurface = Tinta,
    surfaceVariant = SuperficieSuave,
    onSurfaceVariant = TextoSecundario,
    surfaceContainer = Tarjeta,
    surfaceContainerHigh = Tarjeta,
    outline = BordeControl,
    outlineVariant = BordeTarjeta,
    error = Peligro,
    onError = Color.White,
)

@Composable
fun GrifoTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Esquema, typography = Typography, content = content)
}

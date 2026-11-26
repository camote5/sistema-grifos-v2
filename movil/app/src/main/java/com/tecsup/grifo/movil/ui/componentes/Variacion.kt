package com.tecsup.grifo.movil.ui.componentes

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.ui.theme.GrifoTheme
import java.math.BigDecimal
import java.math.RoundingMode

/** Cómo se dibuja un cambio porcentual: flecha (vacía si no cambió), cifra con un decimal y tono. */
data class VariacionVista(val flecha: String, val cifra: String, val tono: Tono)

/** Null si la API no trae variación (no hay dato de ayer): entonces no se dibuja flecha. */
fun variacionDe(valor: BigDecimal?): VariacionVista? {
    if (valor == null) return null
    val cifra = valor.abs().setScale(1, RoundingMode.HALF_UP)
    return when {
        cifra.signum() == 0 -> VariacionVista("", "0.0 %", Tono.NEUTRO)
        valor.signum() > 0 -> VariacionVista("▲", "$cifra %", Tono.EXITO)
        else -> VariacionVista("▼", "$cifra %", Tono.BAJA)
    }
}

/** ▲ verde si subió, ▼ naranja si bajó, sin flecha si no cambió; con el signo en el texto leído por TalkBack. */
@Composable
fun Variacion(valor: BigDecimal?, sufijo: String = "", modifier: Modifier = Modifier) {
    val vista = variacionDe(valor) ?: return
    val lectura = when (vista.tono) {
        Tono.EXITO -> stringResource(R.string.variacion_subio, vista.cifra)
        Tono.BAJA -> stringResource(R.string.variacion_bajo, vista.cifra)
        else -> stringResource(R.string.variacion_igual)
    } + if (sufijo.isNotEmpty()) " $sufijo" else ""
    Row(modifier.semantics(mergeDescendants = true) { }.clearAndSetSemantics { contentDescription = lectura }) {
        val texto = listOf(vista.flecha, vista.cifra, sufijo).filter { it.isNotEmpty() }.joinToString(" ")
        Text(texto, color = vista.tono.texto, style = MaterialTheme.typography.labelMedium)
    }
}

@Preview(showBackground = true)
@Composable
private fun VariacionPreview() {
    GrifoTheme {
        androidx.compose.foundation.layout.Column {
            Variacion(BigDecimal("4.8"), "vs. ayer")
            Variacion(BigDecimal("-1.2"), "vs. ayer")
            Variacion(BigDecimal.ZERO, "vs. ayer")
            Variacion(null)
        }
    }
}

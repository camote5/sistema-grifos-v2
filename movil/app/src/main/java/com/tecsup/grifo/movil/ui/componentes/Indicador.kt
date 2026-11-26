package com.tecsup.grifo.movil.ui.componentes

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.tecsup.grifo.movil.ui.theme.CifraGrande
import com.tecsup.grifo.movil.ui.theme.GrifoTheme
import com.tecsup.grifo.movil.ui.theme.TextoTenue
import java.math.BigDecimal

/** Cifra de hoy: etiqueta, valor grande y una línea de detalle coloreada por tono. */
@Composable
fun Indicador(etiqueta: String, valor: String, detalle: String?, tono: Tono = Tono.NEUTRO, modifier: Modifier = Modifier) {
    Indicador(etiqueta, valor, modifier) {
        if (detalle != null) Text(detalle, color = tono.texto, style = MaterialTheme.typography.labelMedium)
    }
}

/** Con el detalle libre: sirve para una variación (flecha y color). */
@Composable
fun Indicador(etiqueta: String, valor: String, modifier: Modifier = Modifier, detalle: @Composable () -> Unit) {
    TarjetaGrifo(modifier.semantics(mergeDescendants = true) { }) {
        Text(etiqueta, color = TextoTenue, style = MaterialTheme.typography.labelMedium)
        Text(valor, style = CifraGrande, modifier = Modifier.padding(top = 4.dp, bottom = 2.dp))
        detalle()
    }
}

@Preview(showBackground = true)
@Composable
private fun IndicadorPreview() {
    GrifoTheme {
        Column(Modifier.padding(16.dp)) {
            Indicador("Ventas", "S/ 16,240.00") { Variacion(BigDecimal("4.8"), "vs. ayer") }
            Indicador("Cajas abiertas", "5", "3 en E01 · 2 en E02")
        }
    }
}

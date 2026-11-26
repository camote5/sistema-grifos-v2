package com.tecsup.grifo.movil.ui.componentes

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.tecsup.grifo.movil.ui.theme.CabeceraControl
import com.tecsup.grifo.movil.ui.theme.GrifoTheme
import com.tecsup.grifo.movil.ui.theme.TextoControlSobreOscuro
import com.tecsup.grifo.movil.ui.theme.Tinta

/** Selector de una opción entre pocas, sobre la cabecera oscura ("Todas | E01 | E02"). Cada opción mide 48 dp. */
@Composable
fun SelectorSegmentado(opciones: List<String>, elegida: Int, alElegir: (Int) -> Unit, modifier: Modifier = Modifier) {
    val reparto = opciones.size <= 4
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CabeceraControl).padding(4.dp)
            .let { if (reparto) it else it.horizontalScroll(rememberScrollState()) }.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        opciones.forEachIndexed { indice, texto ->
            val activa = indice == elegida
            Box(
                Modifier.let { if (reparto) it.weight(1f) else it.widthIn(min = 96.dp) }
                    .heightIn(min = 48.dp).clip(RoundedCornerShape(9.dp))
                    .background(if (activa) androidx.compose.ui.graphics.Color.White else androidx.compose.ui.graphics.Color.Transparent)
                    .selectable(selected = activa, role = Role.RadioButton, onClick = { alElegir(indice) })
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(texto, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge,
                    color = if (activa) Tinta else TextoControlSobreOscuro)
            }
        }
    }
}

@Preview
@Composable
private fun SelectorPreview() {
    GrifoTheme {
        Box(Modifier.background(Tinta).padding(16.dp)) { SelectorSegmentado(listOf("Todas", "E01", "E02"), 0, {}) }
    }
}

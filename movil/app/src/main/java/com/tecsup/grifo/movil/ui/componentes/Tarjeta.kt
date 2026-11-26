package com.tecsup.grifo.movil.ui.componentes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.tecsup.grifo.movil.ui.theme.BordeTarjeta
import com.tecsup.grifo.movil.ui.theme.GrifoTheme
import com.tecsup.grifo.movil.ui.theme.Tarjeta

/** Tarjeta blanca con borde: la base de cada bloque del prototipo. Con alTocar mide 48 dp como mínimo. */
@Composable
fun TarjetaGrifo(
    modifier: Modifier = Modifier,
    fondo: Color = Tarjeta,
    borde: Color = BordeTarjeta,
    anchoBorde: Int = 1,
    alTocar: (() -> Unit)? = null,
    contenido: @Composable ColumnScope.() -> Unit,
) {
    val forma = RoundedCornerShape(16.dp)
    Column(
        modifier.clip(forma).background(fondo).border(anchoBorde.dp, borde, forma)
            .let { if (alTocar != null) it.clickable(onClick = alTocar) else it }
            .padding(16.dp),
        content = contenido,
    )
}

/** Etiqueta redondeada: "Operando", "De la sede". El tono da el color; el texto, el significado. */
@Composable
fun Pastilla(texto: String, tono: Tono, modifier: Modifier = Modifier, conPunto: Boolean = false) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(tono.fondoPastilla).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (conPunto) Box(Modifier.size(7.dp).clip(CircleShape).background(tono.textoEnPastilla))
        Text(texto, color = tono.textoEnPastilla, style = MaterialTheme.typography.labelMedium)
    }
}

@Preview(showBackground = true)
@Composable
private fun PastillasPreview() {
    GrifoTheme {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TarjetaGrifo {
                Text("Estación Principal", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pastilla("Operando", Tono.EXITO, conPunto = true)
                    Pastilla("Retenido", Tono.AVISO)
                    Pastilla("Manual", Tono.NEUTRO)
                    Pastilla("Bloqueada", Tono.PELIGRO)
                }
            }
        }
    }
}

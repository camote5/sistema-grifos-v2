package com.tecsup.grifo.movil.ui.componentes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.res.stringResource
import com.tecsup.grifo.movil.R
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.tecsup.grifo.movil.ui.theme.GrifoTheme
import com.tecsup.grifo.movil.ui.theme.Tinta
import com.tecsup.grifo.movil.ui.theme.TextoSobreOscuro
import androidx.compose.ui.graphics.Color

/**
 * Cabecera oscura de cada pestaña. Deja sitio a la barra de estado (la app dibuja de borde a borde).
 * encima: saludo sobre el título; subtitulo: línea bajo el título; acciones: a la derecha de la fila superior;
 * alVolver: si la pantalla se abre desde otra (no es una sección), muestra la flecha de volver.
 * extra: lo que va debajo, como el selector de sede.
 */
@Composable
fun CabeceraOscura(
    titulo: String,
    modifier: Modifier = Modifier,
    subtitulo: String? = null,
    encima: String? = null,
    alVolver: (() -> Unit)? = null,
    acciones: (@Composable RowScope.() -> Unit)? = null,
    extra: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().background(Tinta).windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            if (alVolver != null) {
                IconButton(onClick = alVolver, modifier = Modifier.size(48.dp).padding(end = 4.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.volver), tint = Color.White)
                }
            }
            Column(Modifier.weight(1f)) {
                if (encima != null) Text(encima, color = TextoSobreOscuro, style = MaterialTheme.typography.bodyMedium)
                Text(titulo, color = Color.White, style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() })
                if (subtitulo != null) {
                    Text(subtitulo, color = TextoSobreOscuro, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 4.dp))
                }
            }
            if (acciones != null) Row(verticalAlignment = Alignment.CenterVertically, content = acciones)
        }
        extra?.invoke(this)
    }
}

/**
 * Los selectores (período, sede) sobre fondo oscuro, para ir como primer elemento del contenido que se desplaza: en
 * horizontal, una cabecera fija con ellos dejaría una franja mínima para el contenido.
 */
@Composable
fun PanelDeSelectores(modifier: Modifier = Modifier, contenido: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Tinta).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = contenido,
    )
}

@Preview
@Composable
private fun CabeceraPreview() {
    GrifoTheme {
        CabeceraOscura("Precios", subtitulo = "Los precios de cada sede.") {
            SelectorSegmentado(listOf("E01 Principal", "E02 Norte"), 1, {})
        }
    }
}

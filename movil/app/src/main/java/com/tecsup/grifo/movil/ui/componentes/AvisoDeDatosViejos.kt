package com.tecsup.grifo.movil.ui.componentes

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.ui.theme.PeligroSobreSuave
import com.tecsup.grifo.movil.ui.theme.PeligroSuave

/** Cuando falla la última consulta y se siguen mostrando cifras anteriores: dice de qué hora son y deja reintentar. */
@Composable
fun AvisoDeDatosViejos(hora: String, alReintentar: () -> Unit, modifier: Modifier = Modifier) {
    TarjetaGrifo(modifier.fillMaxWidth(), fondo = PeligroSuave, borde = PeligroSobreSuave) {
        Text(stringResource(R.string.datos_desactualizados, hora), color = PeligroSobreSuave, style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = alReintentar, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.reintentar), color = PeligroSobreSuave, fontWeight = FontWeight.Bold)
        }
    }
}

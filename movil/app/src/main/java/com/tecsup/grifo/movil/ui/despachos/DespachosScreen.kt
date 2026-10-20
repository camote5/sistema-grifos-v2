package com.tecsup.grifo.movil.ui.despachos

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.ui.componentes.PantallaDeSeccion
import com.tecsup.grifo.movil.ui.theme.GrifoTheme

/** Sección Despachos. El registro y el envío a la API llegan con GRIFO-38. */
@Composable
fun DespachosScreen() {
    PantallaDeSeccion(stringResource(R.string.seccion_despachos)) {
        Text(stringResource(R.string.despachos_vacio), style = MaterialTheme.typography.bodyMedium)
    }
}

@Preview(showBackground = true)
@Composable
private fun DespachosPreview() {
    GrifoTheme { DespachosScreen() }
}

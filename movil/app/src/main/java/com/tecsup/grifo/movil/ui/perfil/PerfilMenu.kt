package com.tecsup.grifo.movil.ui.perfil

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.ui.componentes.Formato
import com.tecsup.grifo.movil.ui.theme.CabeceraControl
import com.tecsup.grifo.movil.ui.theme.GrifoTheme
import com.tecsup.grifo.movil.ui.theme.Peligro
import com.tecsup.grifo.movil.ui.theme.TextoTenue
import androidx.compose.ui.graphics.Color

/**
 * Botón con las iniciales de quien inició sesión (va en la cabecera oscura) y su menú: Auditoría, Cuenta y
 * Cerrar sesión. Sin estado de negocio: solo sabe si el menú está abierto.
 */
@Composable
fun PerfilMenu(
    nombre: String,
    rol: String,
    alAbrirAuditoria: () -> Unit,
    alAbrirCuenta: () -> Unit,
    alCerrarSesion: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var abierto by rememberSaveable { mutableStateOf(false) }
    Box(modifier) {
        val etiqueta = stringResource(R.string.perfil_menu, nombre)
        IconButton(onClick = { abierto = true }, modifier = Modifier.size(48.dp)
            .semantics { contentDescription = etiqueta }) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(CabeceraControl), contentAlignment = Alignment.Center) {
                Text(Formato.iniciales(nombre).ifEmpty { "?" }, color = Color.White, style = MaterialTheme.typography.labelLarge)
            }
        }
        DropdownMenu(expanded = abierto, onDismissRequest = { abierto = false }) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(nombre, style = MaterialTheme.typography.titleSmall)
                Text(Formato.rol(rol), color = TextoTenue, style = MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider()
            DropdownMenuItem(text = { Text(stringResource(R.string.seccion_auditoria)) },
                onClick = { abierto = false; alAbrirAuditoria() })
            DropdownMenuItem(text = { Text(stringResource(R.string.seccion_ajustes)) },
                onClick = { abierto = false; alAbrirCuenta() })
            HorizontalDivider()
            DropdownMenuItem(text = { Text(stringResource(R.string.cerrar_sesion), color = Peligro) },
                onClick = { abierto = false; alCerrarSesion() })
        }
    }
}

@Preview
@Composable
private fun PerfilMenuPreview() {
    GrifoTheme {
        Box(Modifier.background(com.tecsup.grifo.movil.ui.theme.Tinta).padding(16.dp)) {
            PerfilMenu("María Vargas", "DUENO", {}, {}, {})
        }
    }
}

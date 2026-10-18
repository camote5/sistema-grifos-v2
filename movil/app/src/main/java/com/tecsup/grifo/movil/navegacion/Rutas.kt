package com.tecsup.grifo.movil.navegacion

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.ui.graphics.vector.ImageVector
import com.tecsup.grifo.movil.R
import kotlinx.serialization.Serializable

/** Destinos de la app, con rutas tipadas de Navigation Compose. */
@Serializable
object RutaLogin

@Serializable
object RutaTurno

@Serializable
object RutaDespachos

@Serializable
object RutaCuenta

/** Fuera de la barra inferior: se abre desde Turno (GRIFO-36). */
@Serializable
object RutaSeleccionIsla

/** Las secciones principales, en la barra inferior (GRIFO-35). */
enum class Seccion(val ruta: Any, @param:StringRes val titulo: Int, val icono: ImageVector) {
    TURNO(RutaTurno, R.string.seccion_turno, Icons.Filled.Home),
    DESPACHOS(RutaDespachos, R.string.seccion_despachos, Icons.AutoMirrored.Filled.List),
    CUENTA(RutaCuenta, R.string.seccion_cuenta, Icons.Filled.AccountCircle),
}

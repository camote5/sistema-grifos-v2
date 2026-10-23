package com.tecsup.grifo.movil.navegacion

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import com.tecsup.grifo.movil.R
import kotlinx.serialization.Serializable

/** Destinos de la app del dueño, con rutas tipadas de Navigation Compose. */
@Serializable
object RutaLogin

/** El grafo de las pestañas: comparte el resumen y se descarta al cerrar sesión. */
@Serializable
object RutaPanel

@Serializable
object RutaResumen

@Serializable
object RutaEstaciones

/** El chat con la IA. Los tanques se ven dentro de cada estación. */
@Serializable
object RutaAsistente

@Serializable
object RutaAuditoria

@Serializable
object RutaAjustes

/** El monitor de una estación: se abre desde Resumen o Estaciones, fuera de la barra inferior. */
@Serializable
data class RutaEstacion(val id: Int)

/** Las pestañas de la barra inferior, como en el prototipo. */
enum class Seccion(val ruta: Any, @param:StringRes val titulo: Int, val icono: ImageVector) {
    RESUMEN(RutaResumen, R.string.seccion_resumen, Icons.Filled.Home),
    ESTACIONES(RutaEstaciones, R.string.seccion_estaciones, Icons.Filled.LocationOn),
    ASISTENTE(RutaAsistente, R.string.seccion_asistente, Icons.Filled.Face),
    AUDITORIA(RutaAuditoria, R.string.seccion_auditoria, Icons.AutoMirrored.Filled.List),
    AJUSTES(RutaAjustes, R.string.seccion_ajustes, Icons.Filled.Settings),
}

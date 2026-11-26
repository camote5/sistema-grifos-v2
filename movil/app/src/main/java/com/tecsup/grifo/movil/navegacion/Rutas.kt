package com.tecsup.grifo.movil.navegacion

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.ui.componentes.IconosGrifo
import kotlin.reflect.KClass
import kotlinx.serialization.Serializable

/** Destinos de la app del dueño, con rutas tipadas de Navigation Compose. */
@Serializable
object RutaLogin

/** El grafo de las secciones: se descarta al cerrar sesión. */
@Serializable
object RutaPanel

@Serializable
object RutaInicio

@Serializable
object RutaVentas

@Serializable
object RutaPrecios

@Serializable
object RutaEmergencia

/** El chat con la IA. */
@Serializable
object RutaAsistente

/** Se abre desde el menú de perfil, no desde la barra inferior. */
@Serializable
object RutaAuditoria

@Serializable
object RutaAjustes

/** Todas las estaciones: se abre desde Inicio. */
@Serializable
object RutaEstaciones

/** El monitor de una estación: se abre desde Inicio o Estaciones, fuera de la barra inferior. */
@Serializable
data class RutaEstacion(val id: Int)

/** Las secciones de la barra inferior, en el orden del prototipo. */
enum class Seccion(val ruta: Any, @param:StringRes val titulo: Int, val icono: ImageVector) {
    INICIO(RutaInicio, R.string.seccion_inicio, IconosGrifo.Inicio),
    VENTAS(RutaVentas, R.string.seccion_ventas, IconosGrifo.Ventas),
    PRECIOS(RutaPrecios, R.string.seccion_precios, IconosGrifo.Precios),
    EMERGENCIA(RutaEmergencia, R.string.seccion_emergencia, IconosGrifo.Emergencia),
    ASISTENTE(RutaAsistente, R.string.seccion_asistente, IconosGrifo.Asistente);

    companion object {
        /** La sección a la que pertenece una pantalla; Estaciones y su monitor cuelgan de Inicio. Null si no es de ninguna. */
        fun de(ruta: KClass<*>): Seccion? = when (ruta) {
            RutaInicio::class, RutaEstaciones::class, RutaEstacion::class -> INICIO
            RutaVentas::class -> VENTAS
            RutaPrecios::class -> PRECIOS
            RutaEmergencia::class -> EMERGENCIA
            RutaAsistente::class -> ASISTENTE
            else -> null
        }
    }
}

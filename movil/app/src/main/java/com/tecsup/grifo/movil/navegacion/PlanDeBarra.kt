package com.tecsup.grifo.movil.navegacion

import kotlin.reflect.KClass

/**
 * Qué hacer al tocar una pestaña de la barra. sacarDetalle: antes hay que cerrar Auditoría o Cuenta (se abren encima
 * de una pestaña y no son sección). alRaiz: la pestaña tocada ya es la actual, así que basta volver a su primera pantalla.
 */
data class PlanDeBarra(val sacarDetalle: Boolean, val alRaiz: Boolean)

/** pila: las rutas abiertas, de la base a la cima. */
fun planDeBarra(pila: List<KClass<*>>, destino: Seccion): PlanDeBarra {
    val detalles = setOf<KClass<*>>(RutaAuditoria::class, RutaAjustes::class)
    val sinDetalle = pila.dropLastWhile { it in detalles }
    val actual = sinDetalle.lastOrNull()?.let { Seccion.de(it) }
    return PlanDeBarra(sacarDetalle = sinDetalle.size != pila.size, alRaiz = actual == destino)
}

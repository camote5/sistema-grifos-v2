package com.tecsup.grifo.movil.navegacion

import org.junit.Assert.assertEquals
import org.junit.Test

/** Tocar una pestaña lleva siempre a su pantalla raíz, también desde Auditoría o Cuenta. */
class PlanDeBarraTest {

    @Test
    fun desdeAuditoriaTocarLaPestanaDeLaQueSeVinoVuelveASuRaiz() {
        val pila = listOf(RutaInicio::class, RutaPrecios::class, RutaAuditoria::class)
        assertEquals(PlanDeBarra(sacarDetalle = true, alRaiz = true), planDeBarra(pila, Seccion.PRECIOS))
    }

    @Test
    fun desdeCuentaTocarOtraPestanaLaAbreSinRestaurarCuenta() {
        val pila = listOf(RutaInicio::class, RutaAjustes::class)
        assertEquals(PlanDeBarra(sacarDetalle = true, alRaiz = false), planDeBarra(pila, Seccion.VENTAS))
        assertEquals(PlanDeBarra(sacarDetalle = true, alRaiz = true), planDeBarra(pila, Seccion.INICIO))
    }

    @Test
    fun enUnaPestanaTocarLaMismaVuelveASuRaizYOtraCambia() {
        val pila = listOf(RutaInicio::class, RutaEstaciones::class, RutaEstacion::class)
        assertEquals(PlanDeBarra(sacarDetalle = false, alRaiz = true), planDeBarra(pila, Seccion.INICIO))
        assertEquals(PlanDeBarra(sacarDetalle = false, alRaiz = false), planDeBarra(pila, Seccion.PRECIOS))
    }
}

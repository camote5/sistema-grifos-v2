package com.tecsup.grifo.movil.navegacion

import org.junit.Assert.assertEquals
import org.junit.Test

/** GRIFO-35: la barra inferior tiene tres secciones y Turno, la base de la pila, va primero. */
class SeccionTest {

    @Test
    fun lasSeccionesPrincipalesSonTurnoDespachosYCuenta() {
        assertEquals(listOf(RutaTurno, RutaDespachos, RutaCuenta), Seccion.entries.map { it.ruta })
    }
}

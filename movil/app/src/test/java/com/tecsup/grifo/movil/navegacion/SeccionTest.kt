package com.tecsup.grifo.movil.navegacion

import org.junit.Assert.assertEquals
import org.junit.Test

/** La barra inferior tiene cinco secciones, en el orden del prototipo; Inicio, la base de la pila, va primero. */
class SeccionTest {

    @Test
    fun lasSeccionesSonInicioVentasPreciosEmergenciaYAsistente() {
        assertEquals(listOf(RutaInicio, RutaVentas, RutaPrecios, RutaEmergencia, RutaAsistente), Seccion.entries.map { it.ruta })
    }

    @Test
    fun estacionesYSuMonitorSeAbrenDesdeInicio() {
        assertEquals(Seccion.INICIO, Seccion.de(RutaEstaciones::class))
        assertEquals(Seccion.INICIO, Seccion.de(RutaEstacion::class))
        assertEquals(Seccion.PRECIOS, Seccion.de(RutaPrecios::class))
    }

    @Test
    fun auditoriaYCuentaSeAbrenDelMenuDePerfilYNoSonSeccion() {
        assertEquals(null, Seccion.de(RutaAuditoria::class))
        assertEquals(null, Seccion.de(RutaAjustes::class))
    }
}

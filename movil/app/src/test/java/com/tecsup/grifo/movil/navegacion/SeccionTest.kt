package com.tecsup.grifo.movil.navegacion

import org.junit.Assert.assertEquals
import org.junit.Test

/** La barra inferior tiene las cinco pestañas del prototipo y Resumen, la base de la pila, va primero. */
class SeccionTest {

    @Test
    fun lasPestanasSonResumenEstacionesTanquesAuditoriaYAjustes() {
        assertEquals(listOf(RutaResumen, RutaEstaciones, RutaTanques, RutaAuditoria, RutaAjustes),
            Seccion.entries.map { it.ruta })
    }
}

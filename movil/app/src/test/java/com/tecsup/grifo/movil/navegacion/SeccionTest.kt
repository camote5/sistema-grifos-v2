package com.tecsup.grifo.movil.navegacion

import org.junit.Assert.assertEquals
import org.junit.Test

/** La barra inferior tiene cinco pestañas y Resumen, la base de la pila, va primero. Los tanques van en cada estación. */
class SeccionTest {

    @Test
    fun lasPestanasSonResumenEstacionesAsistenteAuditoriaYAjustes() {
        assertEquals(listOf(RutaResumen, RutaEstaciones, RutaAsistente, RutaAuditoria, RutaAjustes),
            Seccion.entries.map { it.ruta })
    }
}

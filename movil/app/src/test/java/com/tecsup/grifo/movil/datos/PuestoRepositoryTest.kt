package com.tecsup.grifo.movil.datos

import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.IslaApiFalsa
import com.tecsup.grifo.movil.prueba.Islas
import com.tecsup.grifo.movil.prueba.errorHttp
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pruebas de GRIFO-36 sobre PuestoRepository. Criterios de aceptación:
 * 1. El playero ve solo islas y surtidores donde puede trabajar (activos), con lo que despachan.
 * 2. Su elección queda guardada como puesto de trabajo y se borra con la sesión.
 */
class PuestoRepositoryTest {

    private val api = IslaApiFalsa { Islas.grifo }
    private val almacen = AlmacenEnMemoria()
    private val repositorio = PuestoRepository(api, almacen)

    @Test
    fun soloOfreceIslasYSurtidoresActivosConSusCombustibles() = runTest {
        val islas = (repositorio.islasDisponibles() as Resultado.Exito).datos

        assertEquals(listOf("I1", "I2"), islas.map { it.codigo })
        assertEquals(listOf("S1"), islas[0].surtidores.map { it.codigo })
        // Mangueras activas ordenadas por número; cada combustible una sola vez; el GLP inactivo no aparece.
        assertEquals(listOf(1, 2, 3), islas[0].surtidores[0].mangueras.map { it.numero })
        assertEquals(listOf("Gasohol 90", "Diésel B5"), islas[0].surtidores[0].productos)
    }

    @Test
    fun elPuestoElegidoQuedaGuardado() = runTest {
        val islas = (repositorio.islasDisponibles() as Resultado.Exito).datos

        repositorio.elegir(islas[1], islas[1].surtidores[0])

        assertEquals(PuestoTrabajo(2, "I2", "Isla 2", 20, "S2"), repositorio.puestoActual())
    }

    @Test
    fun alCerrarSesionElPuestoSeBorra() = runTest {
        val islas = (repositorio.islasDisponibles() as Resultado.Exito).datos
        repositorio.elegir(islas[0], islas[0].surtidores[0])

        almacen.borrar()

        assertNull(repositorio.puestoActual())
    }

    @Test
    fun unTokenVencidoBorraLaSesion() = runTest {
        almacen.puesto = PuestoTrabajo(1, "I1", "Isla 1", 10, "S1")
        api.responder = { throw errorHttp(401) }

        assertEquals(Resultado.Fallo(ErrorCarga.SESION_VENCIDA), repositorio.islasDisponibles())
        assertNull(almacen.puesto)
    }

    @Test
    fun sinConexionYOtrosErroresSeDistinguen() = runTest {
        api.responder = { throw IOException("sin red") }
        assertEquals(Resultado.Fallo(ErrorCarga.SIN_CONEXION), repositorio.islasDisponibles())

        api.responder = { throw errorHttp(500) }
        assertEquals(Resultado.Fallo(ErrorCarga.DESCONOCIDO), repositorio.islasDisponibles())
    }
}

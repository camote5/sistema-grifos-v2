package com.tecsup.grifo.movil.ui.emergencia

import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.MonitoreoRepository
import com.tecsup.grifo.movil.datos.ResumenCompartido
import com.tecsup.grifo.movil.datos.Sesion
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.EstacionesApiFalsa
import com.tecsup.grifo.movil.prueba.MonitoreoApiFalsa
import com.tecsup.grifo.movil.prueba.ReglaDispatcherPrincipal
import com.tecsup.grifo.movil.prueba.errorHttp
import com.tecsup.grifo.movil.prueba.estacionConVentas
import com.tecsup.grifo.movil.prueba.resumenConDosSedes
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Emergencia: estado de cada sede y bloqueo/desbloqueo con motivo obligatorio, una sola petición y el mensaje de la API. */
class EmergenciaViewModelTest {

    @get:Rule
    val principal = ReglaDispatcherPrincipal()

    private val monitoreo = MonitoreoApiFalsa().apply {
        resumen = { resumenConDosSedes(e2 = estacionConVentas(2, "E02", "4000.00", bloqueada = true, motivo = "Fuga en tanque 2")) }
    }
    private val estaciones = EstacionesApiFalsa()
    private val almacen = AlmacenEnMemoria(Sesion("t", "maria", "DUENO", Long.MAX_VALUE))
    private val viewModel by lazy {
        val repositorio = MonitoreoRepository(monitoreo, estaciones, almacen)
        EmergenciaViewModel(ResumenCompartido(repositorio), repositorio)
    }

    @Test
    fun listaLasSedesConSuEstadoYMotivo() {
        val sedes = viewModel.estado.value.sedes
        assertEquals(listOf("E01", "E02"), sedes.map { it.codigo })
        assertEquals(listOf(false, true), sedes.map { it.bloqueada })
        assertEquals("Fuga en tanque 2", sedes[1].motivo)
    }

    @Test
    fun bloquearSinMotivoNoEnviaNada() {
        viewModel.abrirDialogo(1)
        assertTrue(viewModel.estado.value.dialogo!!.bloquear)
        for (motivo in listOf("", "   ")) {
            viewModel.confirmar(motivo)
            assertEquals(R.string.emergencia_motivo_obligatorio, viewModel.estado.value.dialogo?.error)
        }
        assertTrue(estaciones.bloqueos.isEmpty())
    }

    @Test
    fun unMotivoMasLargoQueLoQueGuardaLaApiNoSeEnvia() {
        viewModel.abrirDialogo(1)
        viewModel.confirmar("x".repeat(201))
        assertEquals(R.string.emergencia_motivo_largo, viewModel.estado.value.dialogo?.error)
        assertTrue(estaciones.bloqueos.isEmpty())
    }

    @Test
    fun bloquearConMotivoEnviaYActualizaElResumen() {
        viewModel.estado.value
        val consultas = monitoreo.consultasDeResumen
        viewModel.abrirDialogo(1)
        viewModel.confirmar("  Fuga en el tanque 1  ")
        assertEquals(listOf(1 to true), estaciones.bloqueos.map { it.first to it.second.bloquear })
        assertEquals("Fuga en el tanque 1", estaciones.bloqueos.single().second.motivo)
        assertNull(viewModel.estado.value.dialogo)
        assertEquals(R.string.emergencia_bloqueada, viewModel.estado.value.mensaje)
        assertTrue(monitoreo.consultasDeResumen > consultas)
    }

    @Test
    fun desbloquearNoPideMotivo() {
        viewModel.abrirDialogo(2)
        assertFalse(viewModel.estado.value.dialogo!!.bloquear)
        viewModel.confirmar("")
        assertEquals(listOf(2 to false), estaciones.bloqueos.map { it.first to it.second.bloquear })
        assertNull(estaciones.bloqueos.single().second.motivo)
        assertEquals(R.string.emergencia_desbloqueada, viewModel.estado.value.mensaje)
    }

    @Test
    fun unDobleToqueEnviaUnaSolaPeticion() {
        estaciones.compuerta = CompletableDeferred()
        viewModel.abrirDialogo(1)
        viewModel.confirmar("Fuga")
        viewModel.confirmar("Fuga")
        assertEquals(1, estaciones.bloqueos.size)
        assertTrue(viewModel.estado.value.dialogo!!.enviando)
        estaciones.compuerta!!.complete(Unit)
        assertNull(viewModel.estado.value.dialogo)
        assertEquals(1, estaciones.bloqueos.size)
    }

    @Test
    fun unErrorDeLaApiMuestraSuMensajeYDejaReintentar() {
        estaciones.bloqueo = { _, _ -> throw errorHttp(403, "Tu rol no tiene permiso para esta operación") }
        viewModel.abrirDialogo(1)
        viewModel.confirmar("Fuga")
        val dialogo = viewModel.estado.value.dialogo!!
        assertEquals("Tu rol no tiene permiso para esta operación", dialogo.mensajeApi)
        assertFalse(dialogo.enviando)
        assertNotNull(viewModel.estado.value.dialogo)
    }

    @Test
    fun sinRedElDialogoSigueAbiertoConUnTextoClaro() {
        estaciones.bloqueo = { _, _ -> throw IOException() }
        viewModel.abrirDialogo(1)
        viewModel.confirmar("Fuga")
        assertEquals(R.string.error_sin_conexion, viewModel.estado.value.dialogo?.error)
        assertFalse(viewModel.estado.value.dialogo!!.enviando)
    }

    @Test
    fun unaSedeQueNoExisteNoAbreDialogo() {
        viewModel.abrirDialogo(99)
        assertNull(viewModel.estado.value.dialogo)
    }

    @Test
    fun desbloquearEsUnaConfirmacionConElNombreDeLaSedeYNoEnviaMotivo() {
        viewModel.abrirDialogo(2)
        assertEquals("Sede E02", viewModel.estado.value.dialogo!!.nombre)
        viewModel.confirmar("un motivo cualquiera")
        assertNull(estaciones.bloqueos.single().second.motivo)
    }

    @Test
    fun unDobleToqueAlDesbloquearEnviaUnaSolaPeticion() {
        estaciones.compuerta = CompletableDeferred()
        viewModel.abrirDialogo(2)
        viewModel.confirmar("")
        viewModel.confirmar("")
        assertEquals(1, estaciones.bloqueos.size)
    }

    @Test
    fun elVacioNoOcultaQueLosDatosEstanDesactualizados() {
        viewModel.estado.value
        monitoreo.resumen = { throw IOException() }
        viewModel.actualizar()
        assertTrue(viewModel.estado.value.datosDesactualizados)
        assertFalse(viewModel.estado.value.mostrarVacio)
    }
}

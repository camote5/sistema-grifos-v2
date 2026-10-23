package com.tecsup.grifo.movil.ui.asistente

import com.tecsup.grifo.movil.datos.AsistenteRepository
import com.tecsup.grifo.movil.datos.Sesion
import com.tecsup.grifo.movil.datos.remoto.AsistenteApi
import com.tecsup.grifo.movil.datos.remoto.PreguntaRequest
import com.tecsup.grifo.movil.datos.remoto.RespuestaAsistenteDto
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.ReglaDispatcherPrincipal
import com.tecsup.grifo.movil.prueba.errorHttp
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Chat con el asistente: la pregunta y la respuesta quedan en el historial; los fallos se explican sin cerrar el chat. */
class AsistenteViewModelTest {

    @get:Rule
    val principal = ReglaDispatcherPrincipal()

    private var responder: suspend (PreguntaRequest) -> RespuestaAsistenteDto = {
        RespuestaAsistenteDto("Hoy se vendió S/ 1,250.50.", "ventas", "modelo", null)
    }
    private val api = object : AsistenteApi {
        val preguntas = mutableListOf<String>()
        override suspend fun preguntar(pregunta: PreguntaRequest): RespuestaAsistenteDto {
            preguntas += pregunta.pregunta
            return responder(pregunta)
        }
    }
    private val almacen = AlmacenEnMemoria(Sesion("t", "maria", "DUENO", Long.MAX_VALUE))
    private val viewModel by lazy { AsistenteViewModel(AsistenteRepository(api, almacen), "sin conexión", "falló") }

    @Test
    fun laPreguntaYLaRespuestaVerificadaQuedanEnElChat() {
        viewModel.escribir("  ¿cuánto vendí hoy?  ")
        viewModel.enviar()
        val estado = viewModel.estado.value
        assertEquals(listOf("¿cuánto vendí hoy?"), api.preguntas)
        assertEquals(listOf(true, false), estado.mensajes.map { it.deUsuario })
        assertEquals("Hoy se vendió S/ 1,250.50.", estado.mensajes[1].texto)
        assertTrue(estado.mensajes[1].verificado)
        assertEquals("", estado.pregunta)
        assertFalse(estado.pensando)
    }

    @Test
    fun unaPreguntaVaciaNoSeEnvia() {
        viewModel.enviar("   ")
        assertTrue(api.preguntas.isEmpty())
        assertFalse(viewModel.estado.value.puedeEnviar)
    }

    @Test
    fun sinConexionSeExplicaYElChatSigue() {
        responder = { throw IOException("sin red") }
        viewModel.enviar("¿cómo están los tanques?")
        val ultimo = viewModel.estado.value.mensajes.last()
        assertEquals("sin conexión", ultimo.texto)
        assertFalse(ultimo.verificado)
    }

    @Test
    fun elMensajeDeLaApiSeMuestraTalCual() {
        responder = { throw errorHttp(429, "Demasiadas preguntas seguidas") }
        viewModel.enviar("¿merma?")
        assertEquals("Demasiadas preguntas seguidas", viewModel.estado.value.mensajes.last().texto)
    }

    @Test
    fun conLaSesionVencidaSeVuelveAlInicio() {
        responder = { throw errorHttp(401) }
        viewModel.enviar("¿ventas?")
        assertTrue(viewModel.estado.value.sesionVencida)
        assertNull(almacen.sesion)
    }
}

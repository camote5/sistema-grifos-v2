package com.tecsup.grifo.movil.ui.asistente

import com.google.gson.JsonSyntaxException
import com.tecsup.grifo.movil.datos.AsistenteRepository
import com.tecsup.grifo.movil.datos.PanoramaRepository
import com.tecsup.grifo.movil.datos.remoto.dto.PanoramaDto
import com.tecsup.grifo.movil.datos.Sesion
import com.tecsup.grifo.movil.datos.remoto.AsistenteApi
import com.tecsup.grifo.movil.datos.remoto.BloqueDto
import com.tecsup.grifo.movil.datos.remoto.ContextoDto
import com.tecsup.grifo.movil.datos.remoto.GrupoDto
import com.tecsup.grifo.movil.datos.remoto.PaginaDeHistorialDto
import com.tecsup.grifo.movil.datos.remoto.TurnoGuardadoDto
import com.tecsup.grifo.movil.datos.remoto.TurnoAnterior
import com.tecsup.grifo.movil.datos.remoto.PreguntaRequest
import com.tecsup.grifo.movil.datos.remoto.RespuestaAsistenteDto
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.PanoramaApiFalsa
import com.tecsup.grifo.movil.prueba.ReglaDispatcherPrincipal
import com.tecsup.grifo.movil.prueba.alertaDePrueba
import com.tecsup.grifo.movil.prueba.panoramaDePrueba
import com.tecsup.grifo.movil.prueba.pronosticoDePrueba
import java.math.BigDecimal
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertSame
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
    private var guardado: suspend () -> PaginaDeHistorialDto = { PaginaDeHistorialDto(emptyList()) }
    private val api = object : AsistenteApi {
        val preguntas = mutableListOf<String>()
        val pedidos = mutableListOf<PreguntaRequest>()
        override suspend fun historial(): PaginaDeHistorialDto = guardado()

        override suspend fun preguntar(pregunta: PreguntaRequest): RespuestaAsistenteDto {
            pedidos += pregunta
            preguntas += pregunta.pregunta
            return responder(pregunta)
        }
    }
    private val almacen = AlmacenEnMemoria(Sesion("t", "maria", "DUENO", Long.MAX_VALUE))
    private val panorama = PanoramaApiFalsa()
    private var ahora = Instant.parse("2026-11-26T14:30:00Z")
    private val viewModel by lazy {
        AsistenteViewModel(AsistenteRepository(api, almacen), PanoramaRepository(panorama, almacen), "sin conexión", "falló") { ahora }
    }

    private fun contexto(herramienta: String) = ContextoDto(herramienta, "hoy", null, null, null, null, null)

    @Test
    fun alAbrirSeVeLoYaConversadoYLaSiguientePreguntaLlevaSoloElUltimoHilo() {
        guardado = {
            PaginaDeHistorialDto(listOf(
                TurnoGuardadoDto(1, "2026-11-20T09:00:00-05:00", "¿merma del mes?", true,
                    RespuestaAsistenteDto("Merma vieja.", "merma", "plantilla", null, contexto("merma"))),
                null,
                TurnoGuardadoDto(2, "2026-11-27T21:30:00-05:00", "¿Quién trabaja mañana?", true,
                    RespuestaAsistenteDto("Horario en prosa.", "horario", "plantilla", null, contexto("horario"),
                        bloques = listOf(BloqueDto("Horario de mañana", listOf(GrupoDto(null, listOf("Mañana: Ana"))), null)))),
                TurnoGuardadoDto(3, "2026-11-27T21:31:00-05:00", "gracias", false,
                    RespuestaAsistenteDto("Con gusto.", "conversacion", "plantilla", null, contexto("conversacion"))),
                TurnoGuardadoDto(4, null, " ", false, null)))
        }
        val mensajes = viewModel.estado.value.mensajes
        assertEquals(listOf("¿merma del mes?", "Merma vieja.", "¿Quién trabaja mañana?", "Horario en prosa.", "gracias", "Con gusto."),
            mensajes.map { it.texto })
        assertEquals(listOf(true, false, true, false, true, false), mensajes.map { it.deUsuario })
        assertEquals("Horario de mañana", mensajes[3].bloques.single().titulo)
        assertTrue(mensajes[3].verificado)
        assertFalse(mensajes[5].verificado)

        viewModel.enviar("¿y pasado mañana?")
        // Solo el último hilo y solo las consultas con datos: ni la merma de la conversación anterior ni el «gracias».
        assertEquals(listOf("¿Quién trabaja mañana?"), api.pedidos.single().historial?.map { it.pregunta })
        assertEquals(8, viewModel.estado.value.mensajes.size)
    }

    @Test
    fun siElHistorialFallaElChatEmpiezaEnBlancoYFunciona() {
        guardado = { throw IOException("sin red") }
        assertTrue(viewModel.estado.value.mensajes.isEmpty())
        viewModel.enviar("ventas de hoy")
        assertEquals("Hoy se vendió S/ 1,250.50.", viewModel.estado.value.mensajes.last().texto)
    }

    @Test
    fun siAlCargarElHistorialLaSesionYaNoValeLaAppVuelveAlInicio() {
        guardado = { throw errorHttp(401) }
        assertTrue(viewModel.estado.value.sesionVencida)
    }

    @Test
    fun laRespuestaConEstructuraLlegaAlChatConSusBloquesYSinLoVacio() {
        responder = {
            RespuestaAsistenteDto("Horario de mañana: Mañana: Ana; Tarde: Luis.", "horario", "plantilla", null, bloques = listOf(
                BloqueDto("Horario de mañana (28/11/2026)", listOf(
                    GrupoDto(null, listOf("Mañana: Ana", "Tarde: Luis", " ")),
                    GrupoDto("Descansan", listOf("Elena")),
                    GrupoDto("Vacío", emptyList()), null, GrupoDto("Con nulos", listOf(null))), ""),
                BloqueDto(" ", null, null), null), resumen = " ")
        }
        viewModel.enviar("¿Quién trabaja mañana?")
        val mensaje = viewModel.estado.value.mensajes.last()
        assertEquals(listOf(Bloque("Horario de mañana (28/11/2026)", listOf(
            Grupo(null, listOf("Mañana: Ana", "Tarde: Luis")), Grupo("Descansan", listOf("Elena"))), null)), mensaje.bloques)
        assertNull(mensaje.resumen)
        assertEquals("Horario de mañana: Mañana: Ana; Tarde: Luis.", mensaje.texto)
    }

    @Test
    fun siRedactoLaIASuFraseEsElResumenYUnAsistenteSinActualizarNoTraeBloques() {
        responder = {
            RespuestaAsistenteDto("Hoy se vendió S/ 1,250.50.", "ventas", "modelo", null,
                bloques = listOf(BloqueDto("Ventas de hoy", listOf(GrupoDto(null, listOf("Total vendido: S/ 1,250.50"))), null)),
                resumen = "Hoy se vendió S/ 1,250.50.")
        }
        viewModel.enviar("ventas de hoy")
        assertEquals("Hoy se vendió S/ 1,250.50.", viewModel.estado.value.mensajes.last().resumen)
        responder = { RespuestaAsistenteDto("Hoy se vendió S/ 1,250.50.", "ventas", "modelo", null) }
        viewModel.enviar("ventas de hoy")
        assertTrue(viewModel.estado.value.mensajes.last().bloques.isEmpty())
    }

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
    fun cadaPreguntaLlevaLosTurnosAnterioresConSuContexto() {
        val contexto = ContextoDto("ventas", "hoy", null, null, null, null, "E02")
        responder = { RespuestaAsistenteDto("Hoy se vendió S/ 1,250.50.", "ventas", "modelo", null, contexto) }
        viewModel.enviar("¿cuánto se vendió hoy en la sede norte?")
        viewModel.enviar("¿y ayer?")
        assertNull(api.pedidos[0].historial)
        assertEquals(
            listOf(TurnoAnterior("¿cuánto se vendió hoy en la sede norte?", "ventas", "hoy", null, null, null, null, "E02")),
            api.pedidos[1].historial,
        )
    }

    @Test
    fun soloSeReenvianLosUltimosCuatroTurnos() {
        responder = { RespuestaAsistenteDto("ok", "ventas", "modelo", null, ContextoDto("ventas", "hoy", null, null, null, null, null)) }
        (1..6).forEach { viewModel.enviar("pregunta $it") }
        assertEquals(listOf("pregunta 2", "pregunta 3", "pregunta 4", "pregunta 5"), api.pedidos[5].historial?.map { it.pregunta })
    }

    @Test
    fun unaRespuestaSinContextoNoEntraAlHistorial() {
        viewModel.enviar("hola")
        viewModel.enviar("¿y ayer?")
        assertNull(api.pedidos[1].historial)
    }

    @Test
    fun unSaludoNoEntraAlHistorialNiSeMarcaComoCifrasDelSistema() {
        responder = { RespuestaAsistenteDto("Hola, María. ¿En qué te ayudo?", "conversacion", "modelo", null, ContextoDto("conversacion", "hoy", null, null, null, null, null)) }
        viewModel.enviar("hola")
        responder = { RespuestaAsistenteDto("Eso no lo puedo consultar.", "fuera_de_alcance", "plantilla", null, ContextoDto("fuera_de_alcance", "hoy", null, null, null, null, null)) }
        viewModel.enviar("¿va a llover?")
        viewModel.enviar("¿y ayer?")
        assertNull(api.pedidos[2].historial)
        assertEquals(listOf(false, false), viewModel.estado.value.mensajes.filter { !it.deUsuario }.take(2).map { it.verificado })
    }

    @Test
    fun elAvisoDeElegirSedeGuardaLaPreguntaPendiente() {
        responder = { RespuestaAsistenteDto("Dime de cuál.", "fuera_de_alcance", "plantilla", null, ContextoDto("tanques", "hoy", null, null, null, null, null)) }
        viewModel.enviar("¿cuánto stock queda?")
        viewModel.enviar("Sede Norte")
        assertEquals(listOf("tanques"), api.pedidos[1].historial?.map { it.herramienta })
    }

    @Test
    fun unFalloNoEntraAlHistorial() {
        responder = { throw IOException("sin red") }
        viewModel.enviar("¿cuánto vendí hoy?")
        responder = { RespuestaAsistenteDto("ok", "ventas", "modelo", null) }
        viewModel.enviar("¿y ayer?")
        assertNull(api.pedidos[1].historial)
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

    // ---- Alertas de precios y pronóstico ----

    private fun disponible() = viewModel.estado.value.precios as EstadoDePrecios.Disponible

    @Test
    fun antesDeConsultarNoSeDibujaNada() {
        assertSame(EstadoDePrecios.Cargando, viewModel.estado.value.precios)
        assertEquals(0, panorama.consultas)
    }

    @Test
    fun conElPanoramaDisponibleSeVenElPronosticoYLasAlertas() {
        viewModel.refrescar()
        val d = disponible()
        assertEquals("SUBIDA_PROBABLE", d.panorama.pronostico!!.resultado)
        assertEquals(2, d.panorama.alertas.size)
        assertFalse(d.panorama.desactualizado)
    }

    @Test
    fun conDisponibleFalsoNoHayTarjetasYSeDiceQueNoEstaDisponible() {
        panorama.respuesta = { panoramaDePrueba(disponible = false, pronostico = null, alertas = emptyList()) }
        viewModel.refrescar()
        assertSame(EstadoDePrecios.NoDisponible, viewModel.estado.value.precios)
    }

    /** Parte de un panorama bueno (así se ve que el fallo lo cambia) y hace fallar la siguiente consulta. */
    private fun fallaDespuesDeUnPanoramaBueno(falla: () -> PanoramaDto?) {
        panorama.respuesta = { panoramaDePrueba() }
        ahora = ahora.plusSeconds(120)
        viewModel.refrescar()
        assertTrue(viewModel.estado.value.precios is EstadoDePrecios.Disponible)
        panorama.respuesta = falla
        ahora = ahora.plusSeconds(120)
        viewModel.refrescar()
        assertSame(EstadoDePrecios.NoDisponible, viewModel.estado.value.precios)
        assertFalse(viewModel.estado.value.sesionVencida)
    }

    @Test
    fun unaRutaAusenteOSinImplementarEsLoMismoQueNoDisponible() {
        fallaDespuesDeUnPanoramaBueno { throw errorHttp(404) }
        fallaDespuesDeUnPanoramaBueno { throw errorHttp(501) }
    }

    @Test
    fun unCuerpoIlegibleEsNoDisponible() = fallaDespuesDeUnPanoramaBueno { throw JsonSyntaxException("basura") }

    @Test
    fun unErrorDeRedEsNoDisponible() = fallaDespuesDeUnPanoramaBueno { throw IOException("sin red") }

    @Test
    fun unPanoramaDesactualizadoSeMarcaConLaHoraDelDato() {
        panorama.respuesta = { panoramaDePrueba(desactualizado = true) }
        viewModel.refrescar()
        val d = disponible()
        assertTrue(d.panorama.desactualizado)
        assertEquals("2026-11-26T09:29:00-05:00", d.panorama.generadoEn)
    }

    @Test
    fun sinHistorialSuficienteNoSeDibujaPorcentaje() {
        panorama.respuesta = { panoramaDePrueba(pronostico = pronosticoDePrueba(aciertos = 2, repasadas = 3, aciertoPct = null)) }
        viewModel.refrescar()
        assertSame(HistorialDelArbol.Insuficiente, disponible().panorama.pronostico!!.historial)
    }

    @Test
    fun conHistorialSeDicenLosAciertosYElPorcentajeQueLlegan() {
        viewModel.refrescar()
        assertEquals(HistorialDelArbol.Suficiente(9, 12, BigDecimal("75.0")), disponible().panorama.pronostico!!.historial)
    }

    @Test
    fun sinPronosticoSoloSeVenLasAlertas() {
        panorama.respuesta = { panoramaDePrueba(pronostico = null) }
        viewModel.refrescar()
        assertNull(disponible().panorama.pronostico)
        assertEquals(2, disponible().panorama.alertas.size)
    }

    @Test
    fun elRefrescoNoCancelaUnaCargaEnCursoNiRepiteLaConsultaAntesDelMinuto() {
        val compuerta = CompletableDeferred<Unit>()
        panorama.compuerta = compuerta
        viewModel.refrescar()
        ahora = ahora.plusSeconds(120)
        viewModel.refrescar()
        assertEquals(1, panorama.consultas)
        compuerta.complete(Unit)
        assertEquals(1, panorama.consultas)
        assertTrue(viewModel.estado.value.precios is EstadoDePrecios.Disponible)
    }

    @Test
    fun elPanoramaSePideUnaVezPorMinutoMientrasSeVeLaPantalla() {
        viewModel.refrescar()
        ahora = ahora.plusSeconds(30)
        viewModel.refrescar()
        assertEquals(1, panorama.consultas)
        ahora = ahora.plusSeconds(31)
        viewModel.refrescar()
        assertEquals(2, panorama.consultas)
    }

    @Test
    fun conElPulsoDeDiezSegundosLaConsultaSeRepiteALosSesentaYNoALosSetenta() {
        viewModel.refrescar()
        ahora = ahora.plusSeconds(50)
        viewModel.refrescar()
        assertEquals(1, panorama.consultas)
        ahora = ahora.plusSeconds(10)
        viewModel.refrescar()
        assertEquals(2, panorama.consultas)
    }

    @Test
    fun conLaSesionVencidaEnElPanoramaSeVuelveAlIngreso() {
        panorama.respuesta = { throw errorHttp(401) }
        viewModel.refrescar()
        assertTrue(viewModel.estado.value.sesionVencida)
        assertNull(almacen.sesion)
    }

    @Test
    fun laSugerenciaDeAlertasSeEnviaComoPreguntaDelChat() {
        viewModel.enviar("¿Hay alertas de precios?")
        assertEquals(listOf("¿Hay alertas de precios?"), api.preguntas)
    }

    @Test
    fun lasAlertasDeIntervencionLlevanAEmergenciaYElRestoNo() {
        assertTrue(alertaDePrueba("ALTA", "CALCULO_RETENIDO").requiereIntervencion)
        assertTrue(alertaDePrueba("ALTA", "LISTA_ILEGIBLE").requiereIntervencion)
        assertFalse(alertaDePrueba("MEDIA", "SENAL_BRUSCA").requiereIntervencion)
    }

    @Test
    fun laHoraDeLasAlertasEsLaDeLima() {
        assertEquals("06:10", horaDeLima("2026-11-26T06:10:00-05:00"))
        assertEquals("06:10", horaDeLima("2026-11-26T11:10:00Z"))
        assertNull(horaDeLima("no es una fecha"))
        assertNull(horaDeLima(null))
    }
}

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
import com.tecsup.grifo.movil.datos.remoto.RevisionDeAvisosDto
import com.tecsup.grifo.movil.datos.remoto.SugerenciaDto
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
    private var anterior: suspend () -> PaginaDeHistorialDto = { PaginaDeHistorialDto(emptyList()) }
    private val api = object : AsistenteApi {
        val preguntas = mutableListOf<String>()
        val pedidos = mutableListOf<PreguntaRequest>()
        val paginasPedidas = mutableListOf<Long?>()
        override suspend fun historial(antes: Long?): PaginaDeHistorialDto {
            paginasPedidas += antes
            return if (antes == null) guardado() else anterior()
        }
        override suspend fun revisarAvisos() = RevisionDeAvisosDto()
        override suspend fun revisarNovedades() = RevisionDeAvisosDto()
        override suspend fun marcarAvisosLeidos() = RevisionDeAvisosDto()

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

    private fun aviso(id: Long, titulo: String = "Cajas que no cuadran: Jorge Huamán") = TurnoGuardadoDto(id,
        "2026-11-28T09:00:00-05:00", "", false,
        RespuestaAsistenteDto("Jorge descuadró 5 de sus 9 cierres.", "aviso", "modelo", null,
            ContextoDto("cajas", "mes", null, "Jorge Huamán", null, null, "E01"),
            bloques = listOf(BloqueDto(titulo, listOf(GrupoDto(null, listOf("Cierres descuadrados: 5 de 9"))), null)),
            resumen = "Jorge descuadró 5 de sus 9 cierres.", aviso = true))

    @Test
    fun unAvisoGuardadoSePintaSinPreguntaYCuentaComoTurnoAnterior() {
        guardado = { PaginaDeHistorialDto(listOf(aviso(9))) }
        val mensajes = viewModel.estado.value.mensajes
        assertEquals(1, mensajes.size)
        assertFalse(mensajes[0].deUsuario)
        assertTrue(mensajes[0].aviso)
        assertEquals(Seguimiento.CAJAS, mensajes[0].seguir)
        assertEquals("Cajas que no cuadran: Jorge Huamán", mensajes[0].bloques[0].titulo)

        viewModel.enviar("¿Qué cajas no cuadraron este mes?")
        val turno = api.pedidos.single().historial!!.single()
        assertEquals("Cajas que no cuadran: Jorge Huamán", turno.pregunta)
        assertEquals("cajas", turno.herramienta)
        assertEquals("Jorge Huamán", turno.trabajador)
    }

    @Test
    fun elSeguimientoDeUnAvisoDeSunatEsElDeLosEnvios() {
        assertEquals(Seguimiento.SUNAT, Seguimiento.de("envios_sunat"))
        assertNull(Seguimiento.de(null))
    }

    @Test
    fun unAvisoQueLlegaConLaRevisionSePintaAlFinalYUnaSolaVez() {
        guardado = { PaginaDeHistorialDto(listOf(aviso(9))) }
        viewModel.recibirAvisos(listOf(aviso(9), aviso(10, "Posible fuga en Regular (tanque T-REG)")))
        viewModel.recibirAvisos(listOf(aviso(10)))
        val mensajes = viewModel.estado.value.mensajes
        assertEquals(listOf("Cajas que no cuadran: Jorge Huamán", "Posible fuga en Regular (tanque T-REG)"),
            mensajes.map { it.bloques[0].titulo })
    }

    @Test
    fun verAnterioresTraeLaPaginaPreviaYLaPoneDelante() {
        guardado = {
            PaginaDeHistorialDto(listOf(TurnoGuardadoDto(51, null, "¿ventas de hoy?", false,
                RespuestaAsistenteDto("Hoy se vendió S/ 10.00.", "ventas", "plantilla", null))), hayMas = true)
        }
        anterior = {
            PaginaDeHistorialDto(listOf(TurnoGuardadoDto(50, null, "¿y ayer?", false,
                RespuestaAsistenteDto("Ayer se vendió S/ 9.00.", "ventas", "plantilla", null))), hayMas = false)
        }
        assertTrue(viewModel.estado.value.hayMas)
        viewModel.verAnteriores()
        assertEquals(listOf(null, 51L), api.paginasPedidas)
        assertEquals(listOf("¿y ayer?", "Ayer se vendió S/ 9.00.", "¿ventas de hoy?", "Hoy se vendió S/ 10.00."),
            viewModel.estado.value.mensajes.map { it.texto })
        assertFalse(viewModel.estado.value.hayMas)
        assertFalse(viewModel.estado.value.cargandoAnteriores)
    }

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

    private fun novedad(id: Long, generadoEn: String? = "2026-11-28T23:10:00-05:00") = TurnoGuardadoDto(id,
        "2026-11-29T08:00:00-05:00", "", false, RespuestaAsistenteDto("La caja de Jorge cerró con S/ 20.00 de menos.",
            "novedad", "plantilla", generadoEn, aviso = true, gesto = "alerta", novedad = "caja_con_faltante"))

    @Test
    fun `la conversacion se conserva al salir de la pestana del asistente y volver`() {
        // El ViewModel vive en el grafo de las secciones: al volver a la pestaña es el mismo y la pantalla le vuelve a
        // pasar toda la lista de nuevos. La pregunta en curso termina aunque no se vea.
        val compuerta = CompletableDeferred<Unit>()
        responder = { compuerta.await(); RespuestaAsistenteDto("Hoy se vendió S/ 10.00.", "ventas", "plantilla", null) }
        viewModel.recibirAvisos(listOf(novedad(7)))
        viewModel.enviar("¿ventas de hoy?")
        assertTrue(viewModel.estado.value.pensando)
        compuerta.complete(Unit) // mientras tanto el dueño estaba en otra pestaña
        viewModel.recibirAvisos(listOf(novedad(7), novedad(8))) // al volver
        assertEquals(listOf("La caja de Jorge cerró con S/ 20.00 de menos.", "¿ventas de hoy?", "Hoy se vendió S/ 10.00.",
            "La caja de Jorge cerró con S/ 20.00 de menos."), viewModel.estado.value.mensajes.map { it.texto })
        assertFalse(viewModel.estado.value.pensando)
    }

    @Test
    fun `una novedad lleva la hora en que paso y no la hora en que se escribio`() {
        guardado = { PaginaDeHistorialDto(listOf(novedad(7), novedad(8, generadoEn = null), aviso(9))) }
        val mensajes = viewModel.estado.value.mensajes
        assertEquals("2026-11-28T23:10:00-05:00", mensajes[0].cuando)
        assertEquals("2026-11-29T08:00:00-05:00", mensajes[1].cuando) // sin la hora del hecho, la del mensaje
        assertEquals("2026-11-28T09:00:00-05:00", mensajes[2].cuando) // un aviso no es una novedad: su hora es la del turno
    }

    @Test
    fun `la hora de un mensaje de otro dia lleva su fecha`() {
        val hoy = java.time.LocalDate.parse("2026-11-29")
        assertEquals("08:00", horaDelMensaje("2026-11-29T08:00:00-05:00", hoy))
        assertEquals("28/11 23:10", horaDelMensaje("2026-11-28T23:10:00-05:00", hoy))
        assertEquals("28/11 23:10", horaDelMensaje("2026-11-29T04:10:00Z", hoy)) // en Lima aún era el 28
        assertNull(horaDelMensaje(null, hoy))
        assertNull(horaDelMensaje("ayer", hoy))
    }

    @Test
    fun `una respuesta trae sus sugerencias a un toque, sin las incompletas`() {
        responder = {
            RespuestaAsistenteDto("Hoy se vendió S/ 1,250.50.", "ventas", "modelo", null, contexto("ventas"),
                sugerencias = listOf(SugerenciaDto("Ventas de ayer", "¿Cuánto se vendió ayer?"), null, SugerenciaDto(" ", "x"),
                    SugerenciaDto("Sin pregunta", null)))
        }
        viewModel.enviar("¿Cuánto se vendió hoy?")
        assertEquals(listOf(Sugerencia("Ventas de ayer", "¿Cuánto se vendió ayer?")), viewModel.estado.value.mensajes.last().sugerencias)
    }

    @Test
    fun `un aviso lleva a la pantalla de la app donde se atiende, si la app la tiene`() {
        assertEquals(Destino.ESTACIONES, Destino.de("tanques"))
        assertEquals(Destino.VENTAS, Destino.de("comprobantes"))
        assertEquals(Destino.PRECIOS, Destino.de("combustibles"))
        // Secciones que solo existen en el panel del administrador, o un asistente sin actualizar.
        assertNull(Destino.de("cajas"))
        assertNull(Destino.de("personal"))
        assertNull(Destino.de(null))
        val conDestino = aviso(7).let { it.copy(respuesta = it.respuesta!!.copy(destino = "tanques")) }
        viewModel.recibirAvisos(listOf(conDestino, aviso(8)))
        assertEquals(listOf(Destino.ESTACIONES, null), viewModel.estado.value.mensajes.map { it.destino })
    }
}

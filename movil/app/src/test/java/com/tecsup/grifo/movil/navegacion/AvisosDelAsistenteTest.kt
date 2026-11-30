package com.tecsup.grifo.movil.navegacion

import com.tecsup.grifo.movil.datos.AsistenteRepository
import com.tecsup.grifo.movil.datos.Sesion
import com.tecsup.grifo.movil.datos.remoto.AsistenteApi
import com.tecsup.grifo.movil.datos.remoto.PaginaDeHistorialDto
import com.tecsup.grifo.movil.datos.remoto.PreguntaRequest
import com.tecsup.grifo.movil.datos.remoto.RespuestaAsistenteDto
import com.tecsup.grifo.movil.datos.remoto.RevisionDeAvisosDto
import com.tecsup.grifo.movil.datos.remoto.TurnoGuardadoDto
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.ReglaDispatcherPrincipal
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** La barra pide al asistente que revise, como mucho cada 10 minutos, y cuenta los avisos sin leer. */
class AvisosDelAsistenteTest {

    @get:Rule
    val principal = ReglaDispatcherPrincipal()

    private var revision: () -> RevisionDeAvisosDto = { RevisionDeAvisosDto(emptyList(), 0) }
    private var novedades: suspend () -> RevisionDeAvisosDto = { RevisionDeAvisosDto(emptyList(), 0) }
    private var pagina: suspend () -> PaginaDeHistorialDto = { PaginaDeHistorialDto(emptyList()) }
    private val api = object : AsistenteApi {
        var revisiones = 0
        var marcados = 0
        var revisionesDeNovedades = 0
        var historiales = 0
        override suspend fun preguntar(pregunta: PreguntaRequest) = RespuestaAsistenteDto("", null, null, null)
        override suspend fun historial(antes: Long?): PaginaDeHistorialDto {
            historiales++
            return pagina()
        }
        override suspend fun revisarNovedades(): RevisionDeAvisosDto {
            revisionesDeNovedades++
            return novedades()
        }
        override suspend fun revisarAvisos(): RevisionDeAvisosDto {
            revisiones++
            return revision()
        }
        override suspend fun marcarAvisosLeidos(): RevisionDeAvisosDto {
            marcados++
            return RevisionDeAvisosDto(sinLeer = 0)
        }
    }
    private var ahora = Instant.parse("2026-11-28T14:00:00Z")
    private val avisos by lazy { AvisosDelAsistente(AsistenteRepository(api, AlmacenEnMemoria(Sesion("t", "maria", "DUENO", Long.MAX_VALUE)))) { ahora } }

    private fun aviso(id: Long) = TurnoGuardadoDto(id, null, "", false, RespuestaAsistenteDto("Aviso.", "aviso", "plantilla", null, aviso = true))

    @Test
    fun revisaAlEmpezarYNoVuelveHastaPasadosDiezMinutos() {
        revision = { RevisionDeAvisosDto(listOf(aviso(1)), 1) }
        avisos.revisar()
        avisos.revisar()
        ahora = ahora.plusSeconds(300)
        avisos.revisar()
        assertEquals(1, api.revisiones)
        assertEquals(1, avisos.sinLeer.value)
        assertEquals(listOf(1L), avisos.nuevos.value.map { it.id })

        revision = { RevisionDeAvisosDto(listOf(aviso(2)), 2) }
        ahora = ahora.plusSeconds(300)
        avisos.revisar()
        assertEquals(2, api.revisiones)
        assertEquals(2, avisos.sinLeer.value)
        assertEquals(listOf(1L, 2L), avisos.nuevos.value.map { it.id })
    }

    @Test
    fun alLeerlosElContadorBajaYSeLeDiceAlAsistenteUnaSolaVez() {
        revision = { RevisionDeAvisosDto(emptyList(), 3) }
        avisos.revisar()
        avisos.leidos()
        avisos.leidos()
        assertEquals(0, avisos.sinLeer.value)
        assertEquals(1, api.marcados)
    }

    @Test
    fun siElAsistenteNoRespondeNoHayContadorNiError() {
        revision = { throw IOException("sin red") }
        avisos.revisar()
        assertEquals(0, avisos.sinLeer.value)
        assertEquals(emptyList<TurnoGuardadoDto>(), avisos.nuevos.value)
    }

    private fun novedad(id: Long, gesto: String? = "alerta", propio: Boolean? = null) = TurnoGuardadoDto(id,
        "2026-11-29T08:00:00-05:00", "", false, RespuestaAsistenteDto("La caja de Jorge cerró con S/ 20.00 de menos.",
            "novedad", "plantilla", "2026-11-28T23:10:00-05:00", aviso = true, gesto = gesto, novedad = "caja_con_faltante",
            propio = propio))

    @Test
    fun `no pide novedades dos veces en menos de 20 segundos`() {
        val compuerta = CompletableDeferred<Unit>()
        novedades = { compuerta.await(); RevisionDeAvisosDto(emptyList(), 0) }
        avisos.revisarNovedades()
        ahora = ahora.plusSeconds(25)
        avisos.revisarNovedades() // la anterior sigue en curso
        assertEquals(1, api.revisionesDeNovedades)
        compuerta.complete(Unit)
        ahora = ahora.plusSeconds(10)
        avisos.revisarNovedades() // 35 s desde la primera: ya toca
        assertEquals(2, api.revisionesDeNovedades)
        ahora = ahora.plusSeconds(19)
        avisos.revisarNovedades()
        assertEquals(2, api.revisionesDeNovedades)
        ahora = ahora.plusSeconds(1)
        avisos.revisarNovedades()
        assertEquals(3, api.revisionesDeNovedades)
        // El pulso de los avisos es aparte.
        avisos.revisar()
        assertEquals(1, api.revisiones)
    }

    @Test
    fun `las novedades nuevas suben el contador y llegan al chat una sola vez`() {
        novedades = { RevisionDeAvisosDto(listOf(novedad(7)), 1) }
        avisos.revisarNovedades()
        novedades = { RevisionDeAvisosDto(listOf(novedad(7), novedad(8, "contento")), 2) }
        ahora = ahora.plusSeconds(20)
        avisos.revisarNovedades()
        assertEquals(2, avisos.sinLeer.value)
        assertEquals(2, avisos.nuevosSinLeer.value)
        assertEquals(listOf(7L, 8L), avisos.nuevos.value.map { it.id })
        assertEquals(8L, avisos.globito.value?.id)
    }

    @Test
    fun `una novedad propia no sube el contador ni pone globito`() {
        novedades = { RevisionDeAvisosDto(listOf(novedad(7, propio = true)), 0) }
        avisos.revisarNovedades()
        assertEquals(listOf(7L), avisos.nuevos.value.map { it.id })
        assertEquals(0, avisos.nuevosSinLeer.value)
        assertNull(avisos.globito.value)
        assertEquals(Gesto.TRANQUILO, avisos.gesto.value)
    }

    @Test
    fun `el gesto es ALERTA con una alerta sin leer y TRANQUILO al marcar leidos`() {
        novedades = { RevisionDeAvisosDto(listOf(novedad(7, "contento"), novedad(8, "alerta"), novedad(9, null)), 3) }
        avisos.revisarNovedades()
        assertEquals(Gesto.ALERTA, avisos.gesto.value)
        assertEquals(8L, avisos.globito.value?.id) // el más grave, aunque no sea el último
        avisos.guardarGlobito()
        assertNull(avisos.globito.value)
        assertEquals(Gesto.ALERTA, avisos.gesto.value)
        avisos.leidos()
        assertEquals(Gesto.TRANQUILO, avisos.gesto.value)
        assertEquals(0, avisos.nuevosSinLeer.value)
        assertEquals(0, avisos.sinLeer.value)
    }

    @Test
    fun `sin gesto un aviso guardado se lee como tranquilo y entre iguales el globito es el mas reciente`() {
        novedades = { RevisionDeAvisosDto(listOf(novedad(7, null), novedad(8, "otro")), 2) }
        avisos.revisarNovedades()
        assertEquals(Gesto.TRANQUILO, avisos.gesto.value)
        assertEquals(8L, avisos.globito.value?.id)
    }

    @Test
    fun `si la revision falla no cambia nada y la siguiente se intenta`() {
        novedades = { RevisionDeAvisosDto(listOf(novedad(7)), 1) }
        avisos.revisarNovedades()
        novedades = { throw IOException("sin red") }
        ahora = ahora.plusSeconds(20)
        avisos.revisarNovedades()
        assertEquals(1, avisos.sinLeer.value)
        assertEquals(Gesto.ALERTA, avisos.gesto.value)
        assertEquals(listOf(7L), avisos.nuevos.value.map { it.id })
        novedades = { RevisionDeAvisosDto(listOf(novedad(8)), 2) }
        ahora = ahora.plusSeconds(20)
        avisos.revisarNovedades()
        assertEquals(3, api.revisionesDeNovedades)
        assertEquals(2, avisos.sinLeer.value)
        assertEquals(listOf(7L, 8L), avisos.nuevos.value.map { it.id })
    }

    @Test
    fun `si otro dispositivo se llevo los nuevos se leen del historial una sola vez`() {
        val pregunta = TurnoGuardadoDto(3, null, "¿ventas de hoy?", false, RespuestaAsistenteDto("S/ 10.00", "ventas", "plantilla", null))
        pagina = { PaginaDeHistorialDto(listOf(novedad(2, "alerta"), pregunta, novedad(4, "alerta", propio = true), novedad(5, "alerta"))) }
        novedades = { RevisionDeAvisosDto(emptyList(), 1) }
        avisos.revisarNovedades()
        assertEquals(1, api.historiales)
        assertEquals(listOf(5L), avisos.nuevos.value.map { it.id }) // solo lo no leído: ni lo viejo, ni lo propio, ni preguntas
        assertEquals(Gesto.ALERTA, avisos.gesto.value)
        assertEquals(5L, avisos.globito.value?.id)
        assertEquals(1, avisos.nuevosSinLeer.value)
        ahora = ahora.plusSeconds(20)
        avisos.revisarNovedades()
        assertEquals(1, api.historiales)
        assertEquals(listOf(5L), avisos.nuevos.value.map { it.id })
    }

    @Test
    fun `si otro equipo leyo todo se cree al servidor y lo siguiente se recupera del historial`() {
        novedades = { RevisionDeAvisosDto(listOf(novedad(7, "contento"), novedad(8, "contento"), novedad(9, "contento")), 3) }
        pagina = { PaginaDeHistorialDto(listOf(novedad(7, "contento"), novedad(8, "contento"), novedad(9, "contento"), novedad(10, "alerta"))) }
        avisos.revisarNovedades()
        assertEquals(3, avisos.nuevosSinLeer.value)

        // El dueño los leyó en el panel: el servidor dice 0 y aquí todo queda leído.
        novedades = { RevisionDeAvisosDto(emptyList(), 0) }
        ahora = ahora.plusSeconds(20)
        avisos.revisarNovedades()
        assertEquals(0, avisos.sinLeer.value)
        assertEquals(0, avisos.nuevosSinLeer.value)
        assertEquals(Gesto.TRANQUILO, avisos.gesto.value)
        assertNull(avisos.globito.value)
        assertEquals(0, api.historiales)

        // Una novedad nueva que se llevó el panel: 1 sin leer sin nuevos; se busca en el historial una sola vez.
        novedades = { RevisionDeAvisosDto(emptyList(), 1) }
        ahora = ahora.plusSeconds(20)
        avisos.revisarNovedades()
        assertEquals(1, api.historiales)
        assertEquals(listOf(7L, 8L, 9L, 10L), avisos.nuevos.value.map { it.id })
        assertEquals(Gesto.ALERTA, avisos.gesto.value)
        assertEquals(10L, avisos.globito.value?.id)
        assertEquals(1, avisos.nuevosSinLeer.value)
        ahora = ahora.plusSeconds(20)
        avisos.revisarNovedades()
        assertEquals(1, api.historiales)
    }

    @Test
    fun `una brecha que el historial no cierra no lo vuelve a pedir en cada revision`() {
        novedades = { RevisionDeAvisosDto(emptyList(), 2) }
        pagina = { throw IOException("sin red") }
        avisos.revisarNovedades()
        ahora = ahora.plusSeconds(20)
        avisos.revisarNovedades()
        assertEquals(1, api.historiales)
        novedades = { RevisionDeAvisosDto(emptyList(), 3) }
        pagina = { PaginaDeHistorialDto(listOf(novedad(5))) }
        ahora = ahora.plusSeconds(20)
        avisos.revisarNovedades()
        assertEquals(2, api.historiales)
        assertEquals(listOf(5L), avisos.nuevos.value.map { it.id })
    }

    @Test
    fun `si se lee el chat mientras se busca en el historial lo encontrado va al chat pero ya leido`() {
        val compuerta = CompletableDeferred<Unit>()
        pagina = { compuerta.await(); PaginaDeHistorialDto(listOf(novedad(5))) }
        novedades = { RevisionDeAvisosDto(emptyList(), 1) }
        avisos.revisarNovedades()
        avisos.leidos() // la pantalla del chat está abierta
        compuerta.complete(Unit)
        assertEquals(listOf(5L), avisos.nuevos.value.map { it.id })
        assertEquals(Gesto.TRANQUILO, avisos.gesto.value)
        assertEquals(0, avisos.nuevosSinLeer.value)
        assertNull(avisos.globito.value)
    }
}

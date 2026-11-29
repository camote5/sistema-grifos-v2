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
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** La barra pide al asistente que revise, como mucho cada 10 minutos, y cuenta los avisos sin leer. */
class AvisosDelAsistenteTest {

    @get:Rule
    val principal = ReglaDispatcherPrincipal()

    private var revision: () -> RevisionDeAvisosDto = { RevisionDeAvisosDto(emptyList(), 0) }
    private val api = object : AsistenteApi {
        var revisiones = 0
        var marcados = 0
        override suspend fun preguntar(pregunta: PreguntaRequest) = RespuestaAsistenteDto("", null, null, null)
        override suspend fun historial(antes: Long?) = PaginaDeHistorialDto(emptyList())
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
}

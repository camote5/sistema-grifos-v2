package com.tecsup.grifo.movil.ui.petroia

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.datos.AsistenteRepository
import com.tecsup.grifo.movil.datos.Sesion
import com.tecsup.grifo.movil.datos.remoto.AsistenteApi
import com.tecsup.grifo.movil.datos.remoto.PaginaDeHistorialDto
import com.tecsup.grifo.movil.datos.remoto.PreguntaRequest
import com.tecsup.grifo.movil.datos.remoto.RespuestaAsistenteDto
import com.tecsup.grifo.movil.datos.remoto.RevisionDeAvisosDto
import com.tecsup.grifo.movil.navegacion.AvisosDelAsistente
import com.tecsup.grifo.movil.navegacion.Gesto
import com.tecsup.grifo.movil.navegacion.RUTAS_DEL_PANEL
import com.tecsup.grifo.movil.navegacion.RutaAjustes
import com.tecsup.grifo.movil.navegacion.RutaAsistente
import com.tecsup.grifo.movil.navegacion.RutaAuditoria
import com.tecsup.grifo.movil.navegacion.RutaEmergencia
import com.tecsup.grifo.movil.navegacion.RutaEstacion
import com.tecsup.grifo.movil.navegacion.RutaEstaciones
import com.tecsup.grifo.movil.navegacion.RutaInicio
import com.tecsup.grifo.movil.navegacion.RutaLogin
import com.tecsup.grifo.movil.navegacion.RutaPrecios
import com.tecsup.grifo.movil.navegacion.RutaVentas
import com.tecsup.grifo.movil.prueba.AlmacenEnMemoria
import com.tecsup.grifo.movil.prueba.ReglaDispatcherPrincipal
import java.io.File
import java.time.Instant
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.w3c.dom.Element

/** Lo que decide la burbuja de PetroIA: dónde se ve, cómo se nombra, qué gesto pone y cuándo se guarda el globito. */
@OptIn(ExperimentalCoroutinesApi::class)
class BurbujaPetroIATest {

    @get:Rule
    val principal = ReglaDispatcherPrincipal()

    @Test
    fun `la burbuja se describe como Abrir PetroIA, 3 mensajes sin leer`() {
        val tres = descripcionDeLaBurbuja(3)
        assertEquals(R.plurals.petroia_abrir_sin_leer, tres.id)
        assertEquals(3, tres.cantidad)
        assertEquals(listOf<Any>(3), tres.args)
        assertEquals("Abrir PetroIA, 3 mensajes sin leer", plural("petroia_abrir_sin_leer", "other").format(3))
        assertEquals("Abrir PetroIA, 1 mensaje sin leer", plural("petroia_abrir_sin_leer", "one").format(1))
        val ninguno = descripcionDeLaBurbuja(0)
        assertEquals(R.string.petroia_abrir, ninguno.id)
        assertNull(ninguno.cantidad)
        assertEquals("Abrir PetroIA", cadena("petroia_abrir"))
    }

    @Test
    fun `sin mensajes no muestra contador`() {
        assertNull(contadorDeLaBurbuja(0))
        assertNull(contadorDeLaBurbuja(-1))
        assertEquals("1", contadorDeLaBurbuja(1))
        assertEquals("12", contadorDeLaBurbuja(12))
    }

    @Test
    fun `la burbuja no se muestra en la pestana del asistente`() {
        assertFalse(mostrarBurbuja(RutaAsistente::class))
        // Ni en el ingreso ni sin pantalla: solo en las del grafo de las secciones.
        assertFalse(mostrarBurbuja(RutaLogin::class))
        assertFalse(mostrarBurbuja(null))
        listOf(RutaInicio::class, RutaVentas::class, RutaPrecios::class, RutaEmergencia::class, RutaEstaciones::class,
            RutaEstacion::class, RutaAuditoria::class, RutaAjustes::class).forEach { assertTrue(it.simpleName, mostrarBurbuja(it)) }
        // Sale de la lista de pantallas del panel: una pantalla nueva del panel lleva la burbuja sin tocar otra lista.
        RUTAS_DEL_PANEL.filter { it != RutaAsistente::class }.forEach { assertTrue(it.simpleName, mostrarBurbuja(it)) }
    }

    @Test
    fun `el globito se guarda a los 6 segundos`() = runTest {
        var guardado = false
        launch { esperarYGuardarGlobito { guardado = true } }
        advanceTimeBy(5_999)
        assertFalse(guardado)
        advanceTimeBy(1)
        runCurrent()
        assertTrue(guardado)
    }

    @Test
    fun `en segundo plano no se piden novedades y al volver se piden en el acto`() = runTest {
        val ciclo = cicloDePrueba()
        ciclo.currentState = Lifecycle.State.RESUMED
        var pedidos = 0
        val revision = launch { ciclo.pedirNovedadesMientrasSeVe { pedidos++ } }
        runCurrent()
        assertEquals(1, pedidos)
        advanceTimeBy(20_000)
        runCurrent()
        assertEquals(2, pedidos)

        // A segundo plano: nada, por largo que sea.
        ciclo.currentState = Lifecycle.State.CREATED
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals(2, pedidos)

        // Al volver se pide en el acto, sin esperar la vuelta de 20 s.
        ciclo.currentState = Lifecycle.State.RESUMED
        runCurrent()
        assertEquals(3, pedidos)
        revision.cancel()
    }

    @Test
    fun `la vuelta de 20 s y el limite del asistente no se saltan ninguna revision`() = runTest {
        var pedidos = 0
        val api = object : AsistenteApi {
            override suspend fun preguntar(pregunta: PreguntaRequest) = RespuestaAsistenteDto("", null, null, null)
            override suspend fun historial(antes: Long?) = PaginaDeHistorialDto(emptyList())
            override suspend fun revisarNovedades(): RevisionDeAvisosDto {
                pedidos++
                return RevisionDeAvisosDto(emptyList(), 0)
            }
            override suspend fun revisarAvisos() = RevisionDeAvisosDto(emptyList(), 0)
            override suspend fun marcarAvisosLeidos() = RevisionDeAvisosDto(sinLeer = 0)
        }
        // Un reloj de pared que atrasa un poco respecto de la espera: cada vuelta de 20 s se lee como 19,98 s.
        val avisos = AvisosDelAsistente(AsistenteRepository(api, AlmacenEnMemoria(Sesion("t", "maria", "DUENO", Long.MAX_VALUE)))) {
            Instant.ofEpochMilli(testScheduler.currentTime * 999 / 1000)
        }
        val ciclo = cicloDePrueba()
        ciclo.currentState = Lifecycle.State.RESUMED
        val revision = launch { ciclo.pedirNovedadesMientrasSeVe(avisos::revisarNovedades) }
        runCurrent()
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(4, pedidos) // a los 0, 20, 40 y 60 s: ninguna vuelta descartada

        // A segundo plano al segundo 61 y de vuelta 16 s después de la última revisión: se pide en el acto.
        advanceTimeBy(1_000)
        ciclo.currentState = Lifecycle.State.CREATED
        advanceTimeBy(15_000)
        runCurrent()
        assertEquals(4, pedidos)
        ciclo.currentState = Lifecycle.State.RESUMED
        runCurrent()
        assertEquals(5, pedidos)
        revision.cancel()
    }

    @Test
    fun `mientras espera una respuesta piensa y si no pone el gesto de los avisos`() {
        assertEquals(Gesto.PENSANDO, gestoDeLaBurbuja(pensando = true, Gesto.ALERTA))
        assertEquals(Gesto.ALERTA, gestoDeLaBurbuja(pensando = false, Gesto.ALERTA))
        assertEquals(Gesto.TRANQUILO, gestoDeLaBurbuja(pensando = false, Gesto.TRANQUILO))
        assertEquals(Gesto.CONTENTO, gestoDeLaBurbuja(pensando = false, Gesto.CONTENTO))
    }

    @Test
    fun `el globito suma +N solo si llego mas de uno`() {
        assertNull(mensajesDeMas(0))
        assertNull(mensajesDeMas(1))
        assertEquals(1, mensajesDeMas(2))
        assertEquals(4, mensajesDeMas(5))
    }

    @Test
    fun `el globito firma PetroIA con la hora del mensaje`() {
        val conHora = rotuloDelGlobito("28/11 23:10")
        assertEquals(R.string.petroia_globito_rotulo, conHora.id)
        assertEquals(listOf<Any>("28/11 23:10"), conHora.args)
        assertEquals("PetroIA · 28/11 23:10", cadena("petroia_globito_rotulo").format("28/11 23:10"))
        assertEquals(R.string.petroia_globito_ahora, rotuloDelGlobito(null).id)
        assertEquals("PetroIA · ahora", cadena("petroia_globito_ahora"))
    }

    @Test
    fun `con las animaciones del sistema apagadas no se anima`() {
        assertFalse(animacionesActivas(0f))
        assertTrue(animacionesActivas(1f))
        assertTrue(animacionesActivas(0.5f))
    }

    private fun cicloDePrueba(): LifecycleRegistry {
        val dueno = object : LifecycleOwner {
            lateinit var registro: LifecycleRegistry
            override val lifecycle: Lifecycle get() = registro
        }
        dueno.registro = LifecycleRegistry.createUnsafe(dueno)
        return dueno.registro
    }

    // Los textos reales de strings.xml (las pruebas corren en la carpeta del módulo), sin Android.
    private val recursos: Element by lazy {
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/values/strings.xml")).documentElement
    }

    private fun cadena(nombre: String): String {
        val nodos = recursos.getElementsByTagName("string")
        return (0 until nodos.length).map { nodos.item(it) as Element }.single { it.getAttribute("name") == nombre }.textContent
    }

    private fun plural(nombre: String, cantidad: String): String {
        val nodos = recursos.getElementsByTagName("plurals")
        val plural = (0 until nodos.length).map { nodos.item(it) as Element }.single { it.getAttribute("name") == nombre }
        val items = plural.getElementsByTagName("item")
        return (0 until items.length).map { items.item(it) as Element }.single { it.getAttribute("quantity") == cantidad }.textContent
    }
}

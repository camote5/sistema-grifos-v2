package com.tecsup.grifo.movil.ui.petroia

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.navegacion.AvisosDelAsistente
import com.tecsup.grifo.movil.navegacion.Gesto
import com.tecsup.grifo.movil.navegacion.RUTAS_DEL_PANEL
import com.tecsup.grifo.movil.navegacion.RutaAsistente
import com.tecsup.grifo.movil.ui.asistente.AsistenteContenido
import com.tecsup.grifo.movil.ui.asistente.Destino
import com.tecsup.grifo.movil.ui.asistente.AsistenteViewModel
import com.tecsup.grifo.movil.ui.asistente.Texto
import com.tecsup.grifo.movil.ui.asistente.horaDelMensaje
import com.tecsup.grifo.movil.ui.componentes.ActualizarCada10Segundos
import com.tecsup.grifo.movil.ui.theme.AvisoBorde
import com.tecsup.grifo.movil.ui.theme.Fondo
import com.tecsup.grifo.movil.ui.theme.GrifoTheme
import com.tecsup.grifo.movil.ui.theme.TextoSecundario
import com.tecsup.grifo.movil.ui.theme.Tinta
import kotlin.reflect.KClass
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Lo que el globito se queda a la vista antes de guardarse. */
private const val GLOBITO_MS = 6_000L

/** Cada cuánto se piden las novedades mientras la app está en primer plano. */
private const val NOVEDADES_MS = 20_000L

/**
 * Lo que las listas de las secciones dejan libre al final para que la burbuja (56 dp, a 16 dp del borde) nunca tape el
 * último elemento ni un botón.
 */
val EspacioDeLaBurbuja = 80.dp

/**
 * Las pantallas del dueño donde flota la burbuja: todas las del grafo de las secciones (`RUTAS_DEL_PANEL`) salvo la del
 * asistente, donde el chat ya está abierto; en el ingreso (o sin pantalla) no hay dueño.
 */
fun mostrarBurbuja(ruta: KClass<*>?): Boolean = ruta != null && ruta != RutaAsistente::class && ruta in RUTAS_DEL_PANEL

/** «Abrir PetroIA» o «Abrir PetroIA, N mensajes sin leer»: el número es el mismo del contador rojo. */
fun descripcionDeLaBurbuja(sinLeer: Int): Texto =
    if (sinLeer > 0) Texto(R.plurals.petroia_abrir_sin_leer, sinLeer, listOf(sinLeer)) else Texto(R.string.petroia_abrir)

/** El número rojo: el `sinLeer` del servidor; sin mensajes no hay contador. */
fun contadorDeLaBurbuja(sinLeer: Int): String? = if (sinLeer > 0) sinLeer.toString() else null

/** El «+N» del globito: los demás mensajes sin leer de esta sesión, aparte del que se muestra. */
fun mensajesDeMas(nuevosSinLeer: Int): Int? = if (nuevosSinLeer > 1) nuevosSinLeer - 1 else null

/** Mientras la conversación compartida espera una respuesta, PetroIA piensa; si no, el gesto de lo no leído. */
fun gestoDeLaBurbuja(pensando: Boolean, gesto: Gesto): Gesto = if (pensando) Gesto.PENSANDO else gesto

/** «PetroIA · 23:10» (o con la fecha si es de otro día); sin hora legible, «PetroIA · ahora». */
fun rotuloDelGlobito(hora: String?): Texto =
    if (hora != null) Texto(R.string.petroia_globito_rotulo, args = listOf(hora)) else Texto(R.string.petroia_globito_ahora)

/** Con la escala de duración en 0 el sistema tiene las animaciones desactivadas. */
fun animacionesActivas(escala: Float): Boolean = escala > 0f

/** El globito se guarda a los 6 s, haya o no animaciones: es una espera, no el final de una animación. */
suspend fun esperarYGuardarGlobito(guardar: () -> Unit) {
    delay(GLOBITO_MS)
    guardar()
}

/** Solo en primer plano: pide en el acto al entrar (y al volver de segundo plano) y luego cada 20 s; fuera, nada. */
suspend fun Lifecycle.pedirNovedadesMientrasSeVe(pedir: () -> Unit) {
    repeatOnLifecycle(Lifecycle.State.RESUMED) {
        while (true) {
            pedir()
            delay(NOVEDADES_MS)
        }
    }
}

/** Pide las novedades mientras la app está en primer plano (el ciclo de vida de la actividad). */
@Composable
fun RevisarNovedadesMientrasSeVe(pedir: () -> Unit) {
    val ciclo = LocalLifecycleOwner.current.lifecycle
    val actual by rememberUpdatedState(pedir)
    LaunchedEffect(ciclo) { ciclo.pedirNovedadesMientrasSeVe { actual() } }
}

/**
 * PetroIA como burbuja flotante, al estilo Messenger: 56 dp, azul, con el número rojo de lo no leído arriba a la derecha
 * y, a su izquierda, el globito con lo último que dijo. Al llegar un mensaje (`llegada` cambia) la burbuja rebota y el
 * número late una vez. El globito no recibe toques (nunca tapa un botón) y se anuncia sin tomar el foco.
 */
@Composable
fun BurbujaPetroIA(
    sinLeer: Int,
    gesto: Gesto,
    globito: String?,
    alTocar: () -> Unit,
    modifier: Modifier = Modifier,
    rotulo: String? = null,
    masMensajes: Int? = null,
    llegada: Any? = globito,
    animar: Boolean = animacionesDelSistema(),
) {
    val recursos = LocalContext.current.resources
    val descripcion = descripcionDeLaBurbuja(sinLeer).resolver(recursos)
    val contador = contadorDeLaBurbuja(sinLeer)
    val rebote = remember { Animatable(0f) }
    val pop = remember { Animatable(1f) }
    // Un globito nuevo empieza oculto (si hay animaciones) y asoma; sin animaciones se ve en el acto.
    val globo = remember(llegada) { Animatable(if (animar && llegada != null) 0f else 1f) }
    LaunchedEffect(llegada) {
        if (llegada == null || !animar) return@LaunchedEffect
        launch { rebote.animateTo(0f, keyframes { durationMillis = 900; 0f at 0; -9f at 270; 0f at 540; -3f at 720; 0f at 900 }) }
        launch { delay(300); pop.animateTo(1f, keyframes { durationMillis = 600; 1f at 0; 1.28f at 240; 1f at 600 }) }
        launch {
            // Asoma en medio segundo y se desvanece al final de sus 6 s.
            globo.animateTo(1f, tween(480))
            delay(GLOBITO_MS * 85 / 100 - 480)
            globo.animateTo(0f, tween((GLOBITO_MS * 15 / 100).toInt()))
        }
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End), verticalAlignment = Alignment.Bottom) {
        // Siempre en la pantalla, vacía si no hay nada que decir: así se anuncia lo que aparece.
        Box(Modifier.weight(1f, fill = false)) {
            if (globito != null) {
                Globito(globito, rotulo ?: rotuloDelGlobito(null).resolver(recursos), gesto == Gesto.ALERTA, masMensajes,
                    Modifier.graphicsLayer { alpha = globo.value; translationY = (1f - globo.value) * 8.dp.toPx() })
            }
        }
        Box(Modifier.size(56.dp).graphicsLayer { translationY = rebote.value.dp.toPx() }) {
            Box(
                Modifier.matchParentSize().shadow(8.dp, CircleShape).clip(CircleShape).background(ACENTO)
                    .border(3.dp, Color.White, CircleShape)
                    .clickable(role = Role.Button, onClick = alTocar)
                    .semantics { contentDescription = descripcion },
                contentAlignment = Alignment.Center,
            ) {
                PetroIA(gesto, Modifier.height(42.dp).aspectRatio(Encuadre.GOTA.proporcion), Encuadre.GOTA, animar,
                    colorDeLosPuntos = Color.White)
            }
            if (contador != null) {
                val forma = RoundedCornerShape(11.dp)
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }
                        .clearAndSetSemantics { }.heightIn(min = 22.dp).widthIn(min = 22.dp).background(CONTADOR, forma)
                        .border(2.dp, Color.White, forma).padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(contador, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** El globito: quién habla y cuándo, el texto (tres renglones a la vista; el lector lo lee entero) y el «+N». */
@Composable
private fun Globito(texto: String, rotulo: String, alerta: Boolean, masMensajes: Int?, modifier: Modifier = Modifier) {
    val forma = RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp)
    // Se anuncia entero (rótulo, texto y «+N») sin tomar el foco.
    Column(
        modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }.widthIn(max = 300.dp).shadow(6.dp, forma)
            .background(MaterialTheme.colorScheme.surface, forma)
            .border(1.dp, MaterialTheme.colorScheme.outline, forma).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(rotulo, color = if (alerta) AvisoBorde else TextoSecundario, style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold)
        Text(texto, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium, maxLines = 3,
            overflow = TextOverflow.Ellipsis)
        if (masMensajes != null) {
            val descripcion = pluralStringResource(R.plurals.petroia_globito_mas, masMensajes, masMensajes)
            Text("+$masMensajes", Modifier.align(Alignment.End).semantics { contentDescription = descripcion }, color = TextoSecundario,
                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * La burbuja en las secciones del dueño, con la conversación compartida del grafo: el gesto pensando mientras espera una
 * respuesta; el globito con lo último que no es propio, que se guarda a los 6 s; y al tocarla, la hoja con el chat, que
 * marca todo como leído.
 */
@Composable
fun PetroIAEnLasSecciones(avisos: AvisosDelAsistente, conversacion: AsistenteViewModel, alAbrirEmergencia: () -> Unit,
    modifier: Modifier = Modifier, alIrA: (Destino) -> Unit = {}) {
    var abierta by rememberSaveable { mutableStateOf(false) }
    val sinLeer by avisos.sinLeer.collectAsStateWithLifecycle()
    val gestoDeAvisos by avisos.gesto.collectAsStateWithLifecycle()
    val turno by avisos.globito.collectAsStateWithLifecycle()
    val nuevosSinLeer by avisos.nuevosSinLeer.collectAsStateWithLifecycle()
    // Solo `pensando`: escribir en la hoja no recompone la capa de la burbuja.
    val pensandoFlujo = remember(conversacion) { conversacion.estado.map { it.pensando }.distinctUntilChanged() }
    val pensando by pensandoFlujo.collectAsStateWithLifecycle(conversacion.estado.value.pensando)
    val gesto = gestoDeLaBurbuja(pensando, gestoDeAvisos)
    val recursos = LocalContext.current.resources
    val globito = turno.takeIf { !abierta }
    LaunchedEffect(globito) { if (globito != null) esperarYGuardarGlobito(avisos::guardarGlobito) }
    BurbujaPetroIA(
        sinLeer = sinLeer,
        gesto = gesto,
        globito = globito?.respuesta?.respuesta?.takeIf { it.isNotBlank() },
        alTocar = {
            avisos.leidos()
            abierta = true
        },
        modifier = modifier,
        rotulo = globito?.let { rotuloDelGlobito(horaDelMensaje(it.hora)).resolver(recursos) },
        masMensajes = mensajesDeMas(nuevosSinLeer),
        llegada = globito?.let { it.id ?: it },
    )
    if (abierta) {
        HojaDePetroIA(avisos, conversacion, gesto, alCerrar = { abierta = false }, alAbrirEmergencia = {
            abierta = false
            alAbrirEmergencia()
        }, alIrA = {
            abierta = false
            alIrA(it)
        })
    }
}

/** El chat en una hoja inferior: la misma conversación de la pestaña; lo que llega con ella abierta queda leído. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HojaDePetroIA(avisos: AvisosDelAsistente, conversacion: AsistenteViewModel, gesto: Gesto, alCerrar: () -> Unit,
    alAbrirEmergencia: () -> Unit, alIrA: (Destino) -> Unit) {
    val hoja = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val alcance = rememberCoroutineScope()
    val cerrar: () -> Unit = { alcance.launch { hoja.hide() }.invokeOnCompletion { if (!hoja.isVisible) alCerrar() } }
    ModalBottomSheet(onDismissRequest = alCerrar, sheetState = hoja, containerColor = Fondo) {
        val estado by conversacion.estado.collectAsStateWithLifecycle()
        val nuevos by avisos.nuevos.collectAsStateWithLifecycle()
        val sinLeer by avisos.sinLeer.collectAsStateWithLifecycle()
        ActualizarCada10Segundos(conversacion::refrescar)
        // La misma regla de la pestaña: con el chat a la vista, lo que llega se pinta aquí y queda leído.
        LaunchedEffect(nuevos) { conversacion.recibirAvisos(nuevos) }
        LaunchedEffect(sinLeer) { if (sinLeer > 0) avisos.leidos() }
        AsistenteContenido(estado, perfil = {}, alEscribir = conversacion::escribir, alEnviar = conversacion::enviar,
            alAbrirEmergencia = alAbrirEmergencia, alVerAnteriores = conversacion::verAnteriores,
            cabecera = { CabeceraDePetroIA(gesto, cerrar) }, alIrA = alIrA)
    }
}

/** El título de la hoja: PetroIA de cuerpo entero, su nombre y el botón de cerrar. */
@Composable
private fun CabeceraDePetroIA(gesto: Gesto, alCerrar: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PetroIA(gesto, Modifier.height(64.dp).aspectRatio(Encuadre.FIGURA.proporcion))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.petroia_titulo), color = Tinta, style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.asistente_subtitulo), color = TextoSecundario, style = MaterialTheme.typography.bodyMedium)
        }
        IconButton(onClick = alCerrar, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.petroia_cerrar), tint = Tinta)
        }
    }
}

@Preview(showBackground = true, widthDp = 380, heightDp = 200)
@Composable
private fun VistaPreviaBurbujaConGlobito() {
    GrifoTheme {
        Box(Modifier.padding(16.dp), contentAlignment = Alignment.BottomEnd) {
            BurbujaPetroIA(3, Gesto.ALERTA, "El tanque de GLP bajó a 17 %. Al ritmo de hoy alcanza hasta el martes.", {},
                Modifier.fillMaxWidth(), rotulo = "PetroIA · 14:05", masMensajes = 2, animar = false)
        }
    }
}

@Preview(showBackground = true, widthDp = 380, heightDp = 120)
@Composable
private fun VistaPreviaBurbujas() {
    GrifoTheme {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Gesto.entries.forEachIndexed { i, gesto -> BurbujaPetroIA(i, gesto, null, {}, animar = false) }
        }
    }
}

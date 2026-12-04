package com.tecsup.grifo.movil.navegacion

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.tecsup.grifo.movil.R
import com.tecsup.grifo.movil.ui.acceso.LoginScreen
import com.tecsup.grifo.movil.ui.acceso.LoginViewModel
import com.tecsup.grifo.movil.ui.asistente.AsistenteScreen
import com.tecsup.grifo.movil.ui.asistente.Destino
import com.tecsup.grifo.movil.ui.asistente.AsistenteViewModel
import com.tecsup.grifo.movil.ui.auditoria.AuditoriaScreen
import com.tecsup.grifo.movil.ui.componentes.ActualizarCada10Segundos
import com.tecsup.grifo.movil.ui.auditoria.AuditoriaViewModel
import com.tecsup.grifo.movil.ui.cuenta.CuentaScreen
import com.tecsup.grifo.movil.ui.cuenta.CuentaViewModel
import com.tecsup.grifo.movil.ui.estacion.EstacionScreen
import com.tecsup.grifo.movil.ui.estacion.EstacionViewModel
import com.tecsup.grifo.movil.ui.emergencia.EmergenciaScreen
import com.tecsup.grifo.movil.ui.emergencia.EmergenciaViewModel
import com.tecsup.grifo.movil.ui.estaciones.EstacionesScreen
import com.tecsup.grifo.movil.ui.estaciones.EstacionesViewModel
import com.tecsup.grifo.movil.ui.perfil.PerfilMenu
import com.tecsup.grifo.movil.ui.precios.PreciosScreen
import com.tecsup.grifo.movil.ui.precios.PreciosViewModel
import com.tecsup.grifo.movil.ui.ventas.VentasScreen
import com.tecsup.grifo.movil.ui.ventas.VentasViewModel
import com.tecsup.grifo.movil.ui.ventas.CompararViewModel
import com.tecsup.grifo.movil.ui.inicio.InicioScreen
import com.tecsup.grifo.movil.ui.inicio.InicioViewModel
import com.tecsup.grifo.movil.ui.petroia.PetroIAEnLasSecciones
import com.tecsup.grifo.movil.ui.petroia.RevisarNovedadesMientrasSeVe
import com.tecsup.grifo.movil.ui.petroia.mostrarBurbuja
import com.tecsup.grifo.movil.ui.theme.AccionSuave
import com.tecsup.grifo.movil.ui.theme.BordeTarjeta
import com.tecsup.grifo.movil.ui.theme.Fondo
import com.tecsup.grifo.movil.ui.theme.Tarjeta
import com.tecsup.grifo.movil.ui.theme.Accion
import com.tecsup.grifo.movil.ui.theme.TextoSecundario

/**
 * Navegación de la app del dueño. Sin sesión: el acceso. Con sesión: cinco secciones con barra inferior (Inicio,
 * Ventas, Precios, Emergencia, PetroIA) y la burbuja de PetroIA encima, salvo en su pestaña; Estaciones y el monitor de una estación se abren desde Inicio, y
 * Auditoría y Cuenta desde el menú de perfil. Cada sección conserva su pila y su estado al cambiar y al girar.
 * Una sesión vencida (401) vacía la pila y lleva al ingreso una sola vez: Atrás no vuelve a ninguna pantalla.
 */
@Composable
fun GrifoNavHost(
    arranque: ArranqueViewModel = viewModel(factory = fabrica { ArranqueViewModel(it.authRepository, it.controlDeSesion) }),
) {
    val destino by arranque.destino.collectAsStateWithLifecycle()
    val inicial = destino
    if (inicial == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val nav = rememberNavController()
    val entrada by nav.currentBackStackEntryAsState()
    val actual = entrada?.destination
    val alSalir = { nav.navigate(RutaLogin) { popUpTo(0) { inclusive = true } } }
    LaunchedEffect(Unit) { arranque.sesionVencida.collect { alSalir() } }
    Scaffold(
        bottomBar = { if (actual != null && esDelPanel(actual)) entrada?.let { BarraDeSecciones(nav, actual, avisosDelAsistente(nav, it)) } },
        containerColor = Fondo,
        // Cada pantalla deja el sitio de la barra de estado: la cabecera oscura se dibuja detrás de ella. A los lados
        // sí se deja el margen del sistema: en horizontal la barra de navegación y la cámara van al costado.
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
    ) { margen ->
        NavHost(navController = nav, startDestination = inicial, modifier = Modifier.padding(margen)) {
            composable<RutaLogin> {
                LoginScreen(
                    viewModel = viewModel(factory = fabrica { LoginViewModel(it.authRepository) }),
                    alIniciarSesion = { nav.navigate(RutaPanel) { popUpTo(RutaLogin) { inclusive = true } } },
                )
            }
            navigation<RutaPanel>(startDestination = RutaInicio) {
                composable<RutaInicio> { pantalla ->
                    val panel = resumenDelPanel(nav, pantalla)
                    InicioScreen(
                        viewModel = viewModel(factory = fabricaConEstado { c, guardado ->
                            InicioViewModel(panel.resumen, c.preciosRepository, c.reportesRepository, c.panoramaRepository, c.authRepository, guardado)
                        }),
                        alAbrirEstacion = { nav.navigate(RutaEstacion(it)) },
                        alAbrirEstaciones = { nav.navigate(RutaEstaciones) },
                        alAbrirEmergencia = { irA(nav, Seccion.EMERGENCIA) },
                        alAbrirPrecios = { irA(nav, Seccion.PRECIOS) },
                        alAbrirVentas = { irA(nav, Seccion.VENTAS) },
                        alAbrirAsistente = { irA(nav, Seccion.ASISTENTE) },
                        perfil = { Perfil(nav, pantalla) },
                    )
                }
                composable<RutaVentas> { pantalla ->
                    val panel = resumenDelPanel(nav, pantalla)
                    val conversacion = conversacionDelAsistente(nav, pantalla)
                    VentasScreen(
                        viewModel = viewModel(factory = fabricaConEstado { contenedor, guardado -> VentasViewModel(panel.resumen, contenedor.reportesRepository, guardado) }),
                        perfil = { Perfil(nav, pantalla) },
                        comparar = viewModel(factory = fabricaConEstado { c, guardado -> CompararViewModel(c.reportesRepository, guardado) }),
                        // La pregunta va a la conversación compartida (la misma del chat y la burbuja) y se abre PetroIA.
                        alPreguntarAPetroIA = { pregunta ->
                            conversacion.enviar(pregunta)
                            irA(nav, Seccion.ASISTENTE)
                        },
                    )
                }
                composable<RutaPrecios> { pantalla ->
                    PreciosScreen(
                        viewModel = viewModel(factory = fabricaConEstado { c, guardado -> PreciosViewModel(c.preciosRepository, guardado, c.panoramaRepository) }),
                        perfil = { Perfil(nav, pantalla) },
                    )
                }
                composable<RutaEmergencia> { pantalla ->
                    val panel = resumenDelPanel(nav, pantalla)
                    EmergenciaScreen(
                        viewModel = viewModel(factory = fabrica { EmergenciaViewModel(panel.resumen, it.monitoreoRepository) }),
                        perfil = { Perfil(nav, pantalla) },
                    )
                }
                composable<RutaEstaciones> { pantalla ->
                    val panel = resumenDelPanel(nav, pantalla)
                    EstacionesScreen(
                        viewModel = viewModel(factory = fabrica { EstacionesViewModel(panel.resumen) }),
                        alVolver = { nav.popBackStack() },
                        alAbrirEstacion = { nav.navigate(RutaEstacion(it)) },
                    )
                }
                composable<RutaAsistente> { pantalla ->
                    AsistenteScreen(
                        viewModel = conversacionDelAsistente(nav, pantalla),
                        avisos = avisosDelAsistente(nav, pantalla),
                        alAbrirEmergencia = { irA(nav, Seccion.EMERGENCIA) },
                        perfil = { Perfil(nav, pantalla) },
                        alIrA = { irAlDestino(nav, it) },
                    )
                }
                composable<RutaAuditoria> { pantalla ->
                    val panel = resumenDelPanel(nav, pantalla)
                    AuditoriaScreen(
                        viewModel = viewModel(factory = fabrica { AuditoriaViewModel(panel.resumen) }),
                        alVolver = { nav.popBackStack() },
                    )
                }
                composable<RutaAjustes> {
                    CuentaScreen(viewModel = viewModel(factory = fabrica { CuentaViewModel(it.authRepository) }),
                        alVolver = { nav.popBackStack() }, alCerrarSesion = alSalir)
                }
                composable<RutaEstacion> { pantalla ->
                    val id = pantalla.toRoute<RutaEstacion>().id
                    EstacionScreen(
                        viewModel = viewModel(key = "estacion-$id", factory = fabrica { EstacionViewModel(it.monitoreoRepository, id) }),
                        alVolver = { nav.popBackStack() },
                        alAbrirEmergencia = { irA(nav, Seccion.EMERGENCIA) },
                    )
                }
            }
        }
        // PetroIA flota sobre las secciones del dueño (no en el ingreso ni en la pestaña del asistente), sobre la barra.
        if (actual != null && esDelPanel(actual) && mostrarBurbuja(RUTAS_DEL_PANEL.firstOrNull { actual.hasRoute(it) })) entrada?.let {
            Box(Modifier.fillMaxSize().padding(margen)) {
                PetroIAEnLasSecciones(avisosDelAsistente(nav, it), conversacionDelAsistente(nav, it), alAbrirEmergencia = { irA(nav, Seccion.EMERGENCIA) },
                    Modifier.align(Alignment.BottomEnd).fillMaxWidth().padding(16.dp), alIrA = { destino -> irAlDestino(nav, destino) })
            }
        }
    }
}

/**
 * El menú de perfil de la cabecera: nombre, Auditoría, Cuenta y Cerrar sesión. Comparte el estado del grafo. Al cerrar
 * sesión espera a que se borre la sesión guardada antes de ir al ingreso.
 */
@Composable
internal fun Perfil(nav: NavHostController, pantalla: NavBackStackEntry) {
    val grafo = remember(pantalla) { nav.getBackStackEntry(RutaPanel) }
    val cuenta: CuentaViewModel = viewModel(viewModelStoreOwner = grafo, factory = fabrica { CuentaViewModel(it.authRepository) })
    val estado by cuenta.estado.collectAsStateWithLifecycle()
    LaunchedEffect(estado.sesionCerrada) {
        if (estado.sesionCerrada) nav.navigate(RutaLogin) { popUpTo(0) { inclusive = true } }
    }
    PerfilMenu(
        nombre = estado.nombre, rol = estado.rol,
        alAbrirAuditoria = { nav.navigate(RutaAuditoria) },
        alAbrirCuenta = { nav.navigate(RutaAjustes) },
        alCerrarSesion = cuenta::cerrarSesion,
    )
}

/** El resumen vive en el grafo de las secciones: una sola consulta en memoria para todas. */
@Composable
private fun resumenDelPanel(nav: NavHostController, pantalla: NavBackStackEntry): ResumenDelPanel {
    val grafo = remember(pantalla) { nav.getBackStackEntry(RutaPanel) }
    return viewModel(viewModelStoreOwner = grafo, factory = fabrica { ResumenDelPanel(it.monitoreoRepository) })
}

/** Los avisos del asistente viven en el grafo de las secciones: la barra los cuenta y el chat los pinta. */
@Composable
private fun avisosDelAsistente(nav: NavHostController, pantalla: NavBackStackEntry): AvisosDelAsistente {
    val grafo = remember(pantalla) { nav.getBackStackEntry(RutaPanel) }
    return viewModel(viewModelStoreOwner = grafo, factory = fabrica { AvisosDelAsistente(it.asistenteRepository) })
}

/** La conversación también vive en el grafo: la pestaña (y la burbuja) comparten una sola y una pregunta en curso sigue al salir. */
@Composable
private fun conversacionDelAsistente(nav: NavHostController, pantalla: NavBackStackEntry): AsistenteViewModel {
    val grafo = remember(pantalla) { nav.getBackStackEntry(RutaPanel) }
    val sinConexion = stringResource(R.string.asistente_sin_conexion)
    val fallo = stringResource(R.string.asistente_fallo)
    return viewModel(viewModelStoreOwner = grafo, factory = fabrica { AsistenteViewModel(it.asistenteRepository, it.panoramaRepository, sinConexion, fallo) })
}

private val RUTAS_DE_SECCION = listOf(RutaInicio::class, RutaEstaciones::class, RutaEstacion::class, RutaVentas::class,
    RutaPrecios::class, RutaEmergencia::class, RutaAsistente::class)

/** Todas las pantallas del grafo de las secciones; de aquí sale también dónde flota la burbuja de PetroIA. */
internal val RUTAS_DEL_PANEL = RUTAS_DE_SECCION + listOf(RutaAuditoria::class, RutaAjustes::class)

private fun esDelPanel(destino: NavDestination): Boolean = !destino.hierarchy.any { it.hasRoute(RutaLogin::class) } &&
    destino.hierarchy.any { it.hasRoute(RutaPanel::class) }

@Composable
private fun BarraDeSecciones(nav: NavHostController, actual: NavDestination, avisos: AvisosDelAsistente) {
    val elegida = RUTAS_DE_SECCION.firstOrNull { actual.hasRoute(it) }?.let { Seccion.de(it) }
    val sinLeer by avisos.sinLeer.collectAsStateWithLifecycle()
    // La barra está en todas las secciones: es quien le pide al asistente que revise (él limita la revisión real).
    ActualizarCada10Segundos(avisos::revisar)
    // Y las novedades de las sedes, cada 20 s mientras la app está en primer plano (también en la pestaña del asistente).
    RevisarNovedadesMientrasSeVe(avisos::revisarNovedades)
    Column {
        HorizontalDivider(color = BordeTarjeta)
        NavigationBar(containerColor = Tarjeta) {
            Seccion.entries.forEach { seccion ->
                NavigationBarItem(
                    selected = seccion == elegida,
                    onClick = { irA(nav, seccion) },
                    icon = {
                        if (seccion == Seccion.ASISTENTE && sinLeer > 0) {
                            val descripcion = pluralStringResource(R.plurals.asistente_avisos_sin_leer, sinLeer, sinLeer)
                            BadgedBox(badge = { Badge(Modifier.semantics { contentDescription = descripcion }) { Text(sinLeer.toString()) } }) {
                                Icon(seccion.icono, contentDescription = null)
                            }
                        } else {
                            Icon(seccion.icono, contentDescription = null)
                        }
                    },
                    label = { Text(stringResource(seccion.titulo)) },
                    alwaysShowLabel = true,
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Accion, selectedTextColor = Accion, indicatorColor = AccionSuave,
                        unselectedIconColor = TextoSecundario, unselectedTextColor = TextoSecundario,
                    ),
                )
            }
        }
    }
}

/**
 * Cambia de sección guardando la pila de la que se deja y restaurando la de la que se abre. Tocar la sección ya
 * elegida vuelve a su primera pantalla. Auditoría y Cuenta se cierran antes, para que nunca se guarden ni se
 * restauren. Atrás desde cualquiera vuelve a Inicio.
 */
/** A dónde lleva un aviso de PetroIA: una sección de la barra o la lista de estaciones (que cuelga de Inicio). */
private fun irAlDestino(nav: NavHostController, destino: Destino) = when (destino) {
    Destino.VENTAS -> irA(nav, Seccion.VENTAS)
    Destino.PRECIOS -> irA(nav, Seccion.PRECIOS)
    Destino.ESTACIONES -> nav.navigate(RutaEstaciones) { launchSingleTop = true }
}

private fun irA(nav: NavHostController, seccion: Seccion) {
    val pila = nav.currentBackStack.value.mapNotNull { entrada ->
        RUTAS_DE_SECCION.plus(listOf(RutaAuditoria::class, RutaAjustes::class)).firstOrNull { entrada.destination.hasRoute(it) }
    }
    val plan = planDeBarra(pila, seccion)
    if (plan.sacarDetalle) nav.popBackStack()
    if (plan.alRaiz) {
        nav.popBackStack(seccion.ruta, inclusive = false)
        return
    }
    nav.navigate(seccion.ruta) {
        popUpTo(RutaInicio) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

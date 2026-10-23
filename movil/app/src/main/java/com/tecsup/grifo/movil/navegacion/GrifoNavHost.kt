package com.tecsup.grifo.movil.navegacion

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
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
import com.tecsup.grifo.movil.ui.auditoria.AuditoriaScreen
import com.tecsup.grifo.movil.ui.cuenta.CuentaScreen
import com.tecsup.grifo.movil.ui.cuenta.CuentaViewModel
import com.tecsup.grifo.movil.ui.estacion.EstacionScreen
import com.tecsup.grifo.movil.ui.estacion.EstacionViewModel
import com.tecsup.grifo.movil.ui.resumen.EstacionesScreen
import com.tecsup.grifo.movil.ui.resumen.ResumenScreen
import com.tecsup.grifo.movil.ui.resumen.ResumenViewModel
import com.tecsup.grifo.movil.ui.asistente.AsistenteScreen
import com.tecsup.grifo.movil.ui.asistente.AsistenteViewModel
import com.tecsup.grifo.movil.ui.theme.AzulSuave

/**
 * Navegación de la app del dueño. Sin sesión: el acceso. Con sesión: cinco pestañas con barra
 * inferior que comparten un solo resumen (se actualiza cada 10 s) y el monitor de cada estación.
 * Al cerrar sesión o vencer el token se vacía la pila: Atrás no vuelve a ninguna pantalla.
 */
@Composable
fun GrifoNavHost(arranque: ArranqueViewModel = viewModel(factory = fabrica { ArranqueViewModel(it.authRepository) })) {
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
    Scaffold(
        bottomBar = { if (actual != null && esSeccion(actual)) BarraDeSecciones(nav, actual) },
        containerColor = Color.White,
    ) { margen ->
        NavHost(navController = nav, startDestination = inicial, modifier = Modifier.padding(margen)) {
            composable<RutaLogin> {
                LoginScreen(
                    viewModel = viewModel(factory = fabrica { LoginViewModel(it.authRepository) }),
                    alIniciarSesion = { nav.navigate(RutaPanel) { popUpTo(RutaLogin) { inclusive = true } } },
                )
            }
            navigation<RutaPanel>(startDestination = RutaResumen) {
                composable<RutaResumen> { pantalla ->
                    ResumenScreen(resumenCompartido(nav, pantalla), { nav.navigate(RutaEstacion(it)) }, alSalir)
                }
                composable<RutaEstaciones> { pantalla ->
                    EstacionesScreen(resumenCompartido(nav, pantalla)) { nav.navigate(RutaEstacion(it)) }
                }
                composable<RutaAsistente> {
                    val sinConexion = stringResource(R.string.asistente_sin_conexion)
                    val fallo = stringResource(R.string.asistente_fallo)
                    AsistenteScreen(
                        viewModel = viewModel(factory = fabrica { AsistenteViewModel(it.asistenteRepository, sinConexion, fallo) }),
                        alVencerSesion = alSalir,
                    )
                }
                composable<RutaAuditoria> { pantalla -> AuditoriaScreen(resumenCompartido(nav, pantalla)) }
                composable<RutaAjustes> {
                    CuentaScreen(viewModel = viewModel(factory = fabrica { CuentaViewModel(it.authRepository) }),
                        alCerrarSesion = alSalir)
                }
                composable<RutaEstacion> { pantalla ->
                    val id = pantalla.toRoute<RutaEstacion>().id
                    EstacionScreen(
                        viewModel = viewModel(key = "estacion-$id", factory = fabrica { EstacionViewModel(it.monitoreoRepository, id) }),
                        alVolver = { nav.popBackStack() },
                        alVencerSesion = alSalir,
                    )
                }
            }
        }
    }
}

/** El resumen vive en el grafo de las pestañas: una sola consulta cada 10 s para todas. */
@Composable
private fun resumenCompartido(nav: NavHostController, pantalla: NavBackStackEntry): ResumenViewModel {
    val grafo = remember(pantalla) { nav.getBackStackEntry(RutaPanel) }
    return viewModel(viewModelStoreOwner = grafo,
        factory = fabrica { ResumenViewModel(it.monitoreoRepository, it.authRepository) })
}

private fun esSeccion(destino: NavDestination): Boolean =
    Seccion.entries.any { seccion -> destino.hierarchy.any { it.hasRoute(seccion.ruta::class) } }

@Composable
private fun BarraDeSecciones(nav: NavHostController, actual: NavDestination) {
    NavigationBar(containerColor = Color.White) {
        Seccion.entries.forEach { seccion ->
            NavigationBarItem(
                selected = actual.hierarchy.any { it.hasRoute(seccion.ruta::class) },
                onClick = { irA(nav, seccion) },
                icon = { Icon(seccion.icono, contentDescription = null) },
                label = { Text(stringResource(seccion.titulo)) },
                colors = NavigationBarItemDefaults.colors(indicatorColor = AzulSuave),
            )
        }
    }
}

/** Una sola copia de cada pestaña con su estado guardado; Atrás desde cualquiera vuelve a Resumen. */
private fun irA(nav: NavHostController, seccion: Seccion) {
    nav.navigate(seccion.ruta) {
        popUpTo(RutaResumen) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

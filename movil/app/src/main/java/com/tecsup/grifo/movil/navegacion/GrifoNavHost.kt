package com.tecsup.grifo.movil.navegacion

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.tecsup.grifo.movil.ui.acceso.LoginScreen
import com.tecsup.grifo.movil.ui.acceso.LoginViewModel
import com.tecsup.grifo.movil.ui.cuenta.CuentaScreen
import com.tecsup.grifo.movil.ui.cuenta.CuentaViewModel
import com.tecsup.grifo.movil.ui.despachos.DespachosScreen
import com.tecsup.grifo.movil.ui.despachos.DespachosViewModel
import com.tecsup.grifo.movil.ui.seleccion.SeleccionIslaScreen
import com.tecsup.grifo.movil.ui.seleccion.SeleccionIslaViewModel
import com.tecsup.grifo.movil.ui.turno.TurnoScreen
import com.tecsup.grifo.movil.ui.turno.TurnoViewModel

/**
 * Navegación de la app (GRIFO-35). Sin sesión: el acceso. Con sesión: tres secciones con barra
 * inferior. Al cambiar de sección se conserva el estado de cada una, y Atrás desde cualquier
 * sección vuelve a Turno antes de salir.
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
    Scaffold(
        bottomBar = { if (actual != null && esSeccion(actual)) BarraDeSecciones(nav, actual) },
    ) { margen ->
        NavHost(navController = nav, startDestination = inicial, modifier = Modifier.padding(margen)) {
            composable<RutaLogin> {
                LoginScreen(
                    viewModel = viewModel(factory = fabrica { LoginViewModel(it.authRepository) }),
                    alIniciarSesion = { nav.navigate(RutaTurno) { popUpTo(RutaLogin) { inclusive = true } } },
                )
            }
            composable<RutaTurno> {
                TurnoScreen(
                    viewModel = viewModel(factory = fabrica { TurnoViewModel(it.puestoRepository) }),
                    alElegirPuesto = { nav.navigate(RutaSeleccionIsla) },
                )
            }
            composable<RutaSeleccionIsla> {
                SeleccionIslaScreen(
                    viewModel = viewModel(factory = fabrica { SeleccionIslaViewModel(it.puestoRepository) }),
                    alTerminar = { nav.popBackStack() },
                    alVencerSesion = { nav.navigate(RutaLogin) { popUpTo(0) { inclusive = true } } },
                )
            }
            composable<RutaDespachos> {
                DespachosScreen(
                    viewModel = viewModel(factory = fabrica { DespachosViewModel(it.puestoRepository, it.despachoRepository) }),
                    alElegirPuesto = { nav.navigate(RutaSeleccionIsla) },
                    alVencerSesion = { nav.navigate(RutaLogin) { popUpTo(0) { inclusive = true } } },
                )
            }
            composable<RutaCuenta> {
                CuentaScreen(
                    viewModel = viewModel(factory = fabrica { CuentaViewModel(it.authRepository) }),
                    // Tras cerrar sesión se vacía la pila: Atrás no vuelve a ninguna sección.
                    alCerrarSesion = { nav.navigate(RutaLogin) { popUpTo(0) { inclusive = true } } },
                )
            }
        }
    }
}

private fun esSeccion(destino: NavDestination): Boolean =
    Seccion.entries.any { seccion -> destino.hierarchy.any { it.hasRoute(seccion.ruta::class) } }

@Composable
private fun BarraDeSecciones(nav: NavHostController, actual: NavDestination) {
    NavigationBar {
        Seccion.entries.forEach { seccion ->
            NavigationBarItem(
                selected = actual.hierarchy.any { it.hasRoute(seccion.ruta::class) },
                onClick = { irA(nav, seccion) },
                icon = { Icon(seccion.icono, contentDescription = null) },
                label = { Text(stringResource(seccion.titulo)) },
            )
        }
    }
}

/**
 * Patrón recomendado para la barra inferior: una sola copia de cada sección y su estado guardado.
 * La base es Turno y no el destino inicial del grafo, porque ese es el acceso cuando la app arranca
 * sin sesión, y el acceso ya no está en la pila.
 */
private fun irA(nav: NavHostController, seccion: Seccion) {
    nav.navigate(seccion.ruta) {
        popUpTo(RutaTurno) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

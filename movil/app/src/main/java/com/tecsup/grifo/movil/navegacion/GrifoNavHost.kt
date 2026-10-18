package com.tecsup.grifo.movil.navegacion

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.tecsup.grifo.movil.ui.acceso.LoginScreen
import com.tecsup.grifo.movil.ui.acceso.LoginViewModel
import com.tecsup.grifo.movil.ui.inicio.InicioScreen
import com.tecsup.grifo.movil.ui.inicio.InicioViewModel

@Composable
fun GrifoNavHost(arranque: ArranqueViewModel = viewModel(factory = fabrica { ArranqueViewModel(it.authRepository) })) {
    val destino by arranque.destino.collectAsStateWithLifecycle()
    val inicial = destino
    if (inicial == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = inicial) {
        composable<RutaLogin> {
            LoginScreen(
                viewModel = viewModel(factory = fabrica { LoginViewModel(it.authRepository) }),
                alIniciarSesion = { nav.navigate(RutaInicio) { popUpTo(RutaLogin) { inclusive = true } } },
            )
        }
        composable<RutaInicio> {
            InicioScreen(
                viewModel = viewModel(factory = fabrica { InicioViewModel(it.authRepository) }),
                // Tras cerrar sesión, Atrás no vuelve a la pantalla anterior.
                alCerrarSesion = { nav.navigate(RutaLogin) { popUpTo(0) { inclusive = true } } },
            )
        }
    }
}

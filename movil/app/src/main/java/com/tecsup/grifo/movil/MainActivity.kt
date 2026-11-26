package com.tecsup.grifo.movil

import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.tecsup.grifo.movil.navegacion.GrifoNavHost
import com.tecsup.grifo.movil.ui.theme.GrifoTheme

/** La única Activity de la app: cada pantalla es un composable dentro de GrifoNavHost. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Cabeceras oscuras bajo la barra de estado: sus íconos van claros.
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT))
        pedirRedLocalEnDesarrollo()
        setContent {
            GrifoTheme { GrifoNavHost() }
        }
    }

    /**
     * Desde Android 17 (API 37), conectarse a la red local, como la PC desde el emulador
     * (10.0.2.2), pide el permiso ACCESS_LOCAL_NETWORK. Solo hace falta en desarrollo: el
     * manifiesto de debug lo declara y aquí se solicita. La versión final usa la API en internet.
     */
    private fun pedirRedLocalEnDesarrollo() {
        if (!BuildConfig.DEBUG || Build.VERSION.SDK_INT < 37) return
        if (checkSelfPermission(PERMISO_RED_LOCAL) == PackageManager.PERMISSION_GRANTED) return
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {}.launch(PERMISO_RED_LOCAL)
    }

    private companion object {
        const val PERMISO_RED_LOCAL = "android.permission.ACCESS_LOCAL_NETWORK"
    }
}

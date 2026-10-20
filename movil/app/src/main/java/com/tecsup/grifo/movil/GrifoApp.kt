package com.tecsup.grifo.movil

import android.app.Application
import com.tecsup.grifo.movil.di.Contenedor

/** Aplicación: crea una sola vez las dependencias que comparten las pantallas. */
class GrifoApp : Application() {

    val contenedor: Contenedor by lazy { Contenedor(this) }
}

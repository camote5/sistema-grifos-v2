package com.tecsup.grifo.movil.navegacion

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.tecsup.grifo.movil.GrifoApp
import com.tecsup.grifo.movil.di.Contenedor

/** Crea un ViewModel con las dependencias del contenedor de la app. */
inline fun <reified VM : ViewModel> fabrica(crossinline crear: (Contenedor) -> VM): ViewModelProvider.Factory =
    viewModelFactory {
        initializer { crear((this[APPLICATION_KEY] as GrifoApp).contenedor) }
    }

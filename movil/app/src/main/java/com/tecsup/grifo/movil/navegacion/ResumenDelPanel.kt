package com.tecsup.grifo.movil.navegacion

import androidx.lifecycle.ViewModel
import com.tecsup.grifo.movil.datos.MonitoreoRepository
import com.tecsup.grifo.movil.datos.ResumenCompartido

/**
 * Guarda el resumen compartido mientras viva el grafo de las secciones: al cerrar sesión se descarta y el
 * siguiente ingreso no ve cifras del anterior.
 */
class ResumenDelPanel(monitoreo: MonitoreoRepository) : ViewModel() {
    val resumen = ResumenCompartido(monitoreo)
}

package com.tecsup.grifo.movil.ui.acceso

import com.tecsup.grifo.movil.datos.ErrorAcceso

data class LoginUiState(
    val username: String = "",
    val password: String = "",
    val cargando: Boolean = false,
    val faltanDatos: Boolean = false,
    val error: ErrorAcceso? = null,
    val sesionIniciada: Boolean = false,
) {
    val puedeEnviar: Boolean get() = !cargando
}

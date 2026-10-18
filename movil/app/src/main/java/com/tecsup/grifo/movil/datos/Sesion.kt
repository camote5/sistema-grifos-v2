package com.tecsup.grifo.movil.datos

/** Sesión del playero guardada en el dispositivo (GRIFO-21). Vence junto con el token de la API. */
data class Sesion(
    val token: String,
    val username: String,
    val rol: String,
    val expiraEnMillis: Long,
) {
    fun estaVigente(ahoraMillis: Long): Boolean = ahoraMillis < expiraEnMillis
}

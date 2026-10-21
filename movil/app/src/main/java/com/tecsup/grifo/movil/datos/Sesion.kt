package com.tecsup.grifo.movil.datos

/**
 * Sesión del dueño (o del administrador) guardada en el dispositivo. Vence junto con el token de
 * la API. nombre es el que muestran las pantallas.
 */
data class Sesion(
    val token: String,
    val username: String,
    val rol: String,
    val expiraEnMillis: Long,
    val nombre: String = username,
) {
    fun estaVigente(ahoraMillis: Long): Boolean = ahoraMillis < expiraEnMillis
}

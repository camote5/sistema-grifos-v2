package com.tecsup.grifo.movil.datos

/** Dónde trabaja el playero en este turno: una isla y uno de sus surtidores (GRIFO-36). */
data class PuestoTrabajo(
    val islaId: Int,
    val islaCodigo: String,
    val islaNombre: String,
    val surtidorId: Int,
    val surtidorCodigo: String,
)

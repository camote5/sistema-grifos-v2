package com.tecsup.grifo.movil.datos.remoto.dto

data class BloqueoRequest(val bloquear: Boolean, val motivo: String?)

data class EstacionDto(val id: Int, val nombre: String, val bloqueada: Boolean, val bloqueoMotivo: String?)

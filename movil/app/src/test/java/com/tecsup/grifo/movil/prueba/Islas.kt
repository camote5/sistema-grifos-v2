package com.tecsup.grifo.movil.prueba

import com.tecsup.grifo.movil.datos.remoto.IslaDto
import com.tecsup.grifo.movil.datos.remoto.MangueraDto
import com.tecsup.grifo.movil.datos.remoto.SurtidorDto

/** Datos de prueba de la estructura del grifo, con algo inactivo en cada nivel. */
object Islas {
    fun manguera(id: Int, numero: Int, producto: String, activa: Boolean = true) =
        MangueraDto(id, numero, activa, 1, "TQ-1", 1, producto.take(3).uppercase(), producto)

    val grifo = listOf(
        IslaDto(1, "I1", "Isla 1", true, listOf(
            SurtidorDto(10, "S1", true, listOf(
                manguera(100, 2, "Diésel B5"),
                manguera(101, 1, "Gasohol 90"),
                manguera(102, 3, "Gasohol 90"),
                manguera(103, 4, "GLP", activa = false),
            )),
            SurtidorDto(11, "S9", false, listOf(manguera(110, 1, "Gasohol 95"))),
        )),
        IslaDto(2, "I2", "Isla 2", true, listOf(SurtidorDto(20, "S2", true, listOf(manguera(200, 1, "Diésel B5"))))),
        IslaDto(3, "I3", "Isla cerrada", false, listOf(SurtidorDto(30, "S3", true, emptyList()))),
        IslaDto(4, "I4", "Isla sin surtidores activos", true, listOf(SurtidorDto(40, "S4", false, emptyList()))),
    )
}

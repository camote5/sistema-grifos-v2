package com.tecsup.grifo.movil.prueba

import com.tecsup.grifo.movil.datos.remoto.DespachoApi
import com.tecsup.grifo.movil.datos.remoto.DespachoDto
import com.tecsup.grifo.movil.datos.remoto.DespachoRequest
import java.math.BigDecimal
import java.math.RoundingMode
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.HttpException
import retrofit2.Response

/**
 * API de despachos simulada: como la real, calcula el monto con el precio y no duplica un uuid
 * repetido. falla permite simular un error en el próximo envío.
 */
class DespachoApiFalsa(private val precio: BigDecimal = BigDecimal("17.00")) : DespachoApi {
    val guardados = linkedMapOf<String, DespachoDto>()
    val recibidos = mutableListOf<DespachoRequest>()
    var falla: (() -> Nothing)? = null

    override suspend fun registrar(solicitud: DespachoRequest): DespachoDto {
        recibidos += solicitud
        falla?.let { falla = null; it() }
        return guardados.getOrPut(solicitud.uuidDispositivo) {
            DespachoDto(guardados.size + 1L, solicitud.uuidDispositivo, solicitud.mangueraId, 1, "S1", "Gasohol 90",
                "2026-10-18T09:15:00-05:00", solicitud.galones, precio,
                solicitud.galones.multiply(precio).setScale(2, RoundingMode.HALF_UP))
        }
    }

    override suspend fun listarDeHoy(mangueraId: Int?): List<DespachoDto> = guardados.values.reversed()
}

fun errorConDetalle(codigo: Int, detalle: String) = HttpException(
    Response.error<Any>(codigo, """{"title":"Operación no permitida","status":$codigo,"detail":"$detalle"}""".toResponseBody()))

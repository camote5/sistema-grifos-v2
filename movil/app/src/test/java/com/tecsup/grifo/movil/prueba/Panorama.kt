package com.tecsup.grifo.movil.prueba

import com.google.gson.Gson
import com.tecsup.grifo.movil.datos.remoto.PanoramaApi
import com.tecsup.grifo.movil.datos.remoto.dto.AlertaDto
import com.tecsup.grifo.movil.datos.remoto.dto.CondicionDto
import com.tecsup.grifo.movil.datos.remoto.dto.PanoramaDto
import com.tecsup.grifo.movil.datos.remoto.dto.PronosticoDto
import java.math.BigDecimal
import kotlinx.coroutines.CompletableDeferred

/** API del panorama de precios simulada: cuenta las consultas y responde lo que diga cada prueba. */
class PanoramaApiFalsa : PanoramaApi {
    var consultas = 0
    var respuesta: () -> PanoramaDto? = { panoramaDePrueba() }
    /** Si una prueba pone una compuerta, la consulta espera a que se complete. */
    var compuerta: CompletableDeferred<Unit>? = null

    override suspend fun panorama(): PanoramaDto? {
        consultas++
        compuerta?.await()
        return respuesta()
    }
}

fun alertaDePrueba(gravedad: String, tipo: String = "SENAL_BRUSCA", titulo: String = "Aviso de prueba", desde: String? = "2026-11-26T06:10:00-05:00") =
    AlertaDto(tipo = tipo, gravedad = gravedad, titulo = titulo, detalle = "Detalle", sede = null, producto = null,
        productoDelRango = null, desde = desde)

fun pronosticoDePrueba(aciertos: Int? = 9, repasadas: Int? = 12, aciertoPct: String? = "75.0") = PronosticoDto(
    resultado = "SUBIDA_PROBABLE", titulo = "Próxima lista: probable subida",
    condiciones = listOf(
        CondicionDto("Brent en 3 días > 4 %", "6.1", true),
        CondicionDto("Dólar en 7 días > 1 %", "0.4", false),
        CondicionDto("Días desde la última lista ≥ 6", null, null)),
    aciertos = aciertos, repasadas = repasadas, aciertoPct = aciertoPct?.let { BigDecimal(it) },
    rangoMin = BigDecimal("0.30"), rangoMax = BigDecimal("0.60"), productoDelRango = "Regular")

fun panoramaDePrueba(
    disponible: Boolean = true, desactualizado: Boolean = false,
    pronostico: PronosticoDto? = pronosticoDePrueba(),
    alertas: List<AlertaDto> = listOf(alertaDePrueba("ALTA", "CALCULO_RETENIDO"), alertaDePrueba("MEDIA")),
) = PanoramaDto(disponible = disponible, consultadoEn = "2026-11-26T09:30:00-05:00", desactualizado = desactualizado,
    generadoEn = "2026-11-26T09:29:00-05:00", senales = emptyList(), pronostico = pronostico, alertas = alertas)

/** Lee el JSON con un Gson por defecto, como el convertidor de Retrofit. No pasa por Retrofit: no prueba cuerpo vacío ni 204. */
fun panoramaDeJson(json: String): PanoramaDto = Gson().fromJson(json, PanoramaDto::class.java)

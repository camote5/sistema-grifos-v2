package com.tecsup.grifo.movil.prueba

import com.tecsup.grifo.movil.datos.remoto.EstacionesApi
import com.tecsup.grifo.movil.datos.remoto.ProductosApi
import com.tecsup.grifo.movil.datos.remoto.dto.BloqueoRequest
import com.tecsup.grifo.movil.datos.remoto.dto.CalculoDto
import com.tecsup.grifo.movil.datos.remoto.dto.EstacionDto
import com.tecsup.grifo.movil.datos.remoto.dto.PrecioHistorialDto
import com.tecsup.grifo.movil.datos.remoto.dto.PrecioPorEstacionDto
import com.tecsup.grifo.movil.datos.remoto.dto.PrecioDeEmergenciaDto
import com.tecsup.grifo.movil.datos.remoto.dto.PrecioDeEmergenciaRequest
import com.tecsup.grifo.movil.datos.remoto.dto.ProductoDto
import java.math.BigDecimal
import kotlinx.coroutines.CompletableDeferred

/** API de productos y precios simulada: cada prueba decide qué responde y guarda lo que recibió. */
class ProductosApiFalsa : ProductosApi {
    var productos: () -> List<ProductoDto> = { listOf(ProductoDto(1, "G90", "Gasohol 90", BigDecimal("16.90"))) }
    var porEstacion: (Int) -> List<PrecioPorEstacionDto> = { listOf(precioDeEstacion(1, "E01"), precioDeEstacion(2, "E02")) }
    var deHistorial: (Int, Int?) -> List<PrecioHistorialDto> = { _, _ -> emptyList() }
    var precio: (PrecioDeEmergenciaRequest) -> PrecioDeEmergenciaDto = { PrecioDeEmergenciaDto(it.precio) }
    val precios = mutableListOf<PrecioDeEmergenciaRequest>()
    val historiales = mutableListOf<Pair<Int, Int?>>()
    var consultasDePrecios = 0

    override suspend fun combustibles(tipo: String, soloActivos: Boolean) = productos()
    override suspend fun preciosPorEstacion(productoId: Int): List<PrecioPorEstacionDto> {
        consultasDePrecios++
        return porEstacion(productoId)
    }
    override suspend fun historial(productoId: Int, estacionId: Int?): List<PrecioHistorialDto> {
        historiales += productoId to estacionId
        return deHistorial(productoId, estacionId)
    }
    /** Si una prueba la pone, la llamada espera a que se complete (para simular una respuesta lenta). */
    var compuerta: CompletableDeferred<Unit>? = null

    override suspend fun fijarPrecio(peticion: PrecioDeEmergenciaRequest): PrecioDeEmergenciaDto {
        precios += peticion
        compuerta?.await()
        return precio(peticion)
    }

    /** Los cálculos de ms-precios por sede; cada consulta se guarda como "E01|60". */
    var calculos: (String, Int) -> List<CalculoDto?>? = { _, _ -> emptyList() }
    val consultasDeCalculos = mutableListOf<String>()

    override suspend fun calculos(sede: String, limite: Int): List<CalculoDto?>? {
        consultasDeCalculos += "$sede|$limite"
        return calculos.invoke(sede, limite)
    }
}

/** Un cálculo de ms-precios para una sede y un combustible (clave del catálogo). */
fun calculoDePrueba(id: Long, sede: String, producto: String, precio: String?, resultado: String = "PUBLICADO",
    motivo: String? = null, costo: String? = "14.10", lista: String? = "2026-118") =
    CalculoDto(id, sede, producto, lista, costo?.let { BigDecimal(it) }, precio?.let { BigDecimal(it) }, resultado, motivo,
        "2026-12-03T06:00:00-05:00", "2026-12-03T05:58:00-05:00")

/** Bloqueo de estaciones simulado. */
class EstacionesApiFalsa : EstacionesApi {
    var bloqueo: (Int, BloqueoRequest) -> EstacionDto = { id, s -> EstacionDto(id, "Los Olivos", s.bloquear, s.motivo) }
    val bloqueos = mutableListOf<Pair<Int, BloqueoRequest>>()
    /** Si una prueba la pone, la llamada espera a que se complete (para simular una respuesta lenta). */
    var compuerta: CompletableDeferred<Unit>? = null

    override suspend fun bloqueo(estacionId: Int, solicitud: BloqueoRequest): EstacionDto {
        bloqueos += estacionId to solicitud
        compuerta?.await()
        return bloqueo.invoke(estacionId, solicitud)
    }
}

fun precioDeEstacion(id: Int, codigo: String, precio: String = "16.90", origen: String = "ESTACION") =
    PrecioPorEstacionDto(id, codigo, "Sede $codigo", BigDecimal(precio), "2026-11-19T06:10:00-05:00", origen)

/** Un precio del historial que rige desde la fecha indicada (ISO con hora de Lima). */
fun precioHistorico(precio: String, desde: String, vigente: Boolean = false) =
    PrecioHistorialDto(BigDecimal(precio), desde, if (vigente) null else desde, vigente, 1)

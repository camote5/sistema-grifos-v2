package com.tecsup.grifo.movil.prueba

import com.tecsup.grifo.movil.datos.remoto.EstacionesApi
import com.tecsup.grifo.movil.datos.remoto.ProductosApi
import com.tecsup.grifo.movil.datos.remoto.dto.BloqueoRequest
import com.tecsup.grifo.movil.datos.remoto.dto.EstacionDto
import com.tecsup.grifo.movil.datos.remoto.dto.PrecioHistorialDto
import com.tecsup.grifo.movil.datos.remoto.dto.PrecioPorEstacionDto
import com.tecsup.grifo.movil.datos.remoto.dto.PrecioRequest
import com.tecsup.grifo.movil.datos.remoto.dto.ProductoDto
import java.math.BigDecimal

/** API de productos y precios simulada: cada prueba decide qué responde y guarda lo que recibió. */
class ProductosApiFalsa : ProductosApi {
    var productos: () -> List<ProductoDto> = { listOf(ProductoDto(1, "G90", "Gasohol 90", BigDecimal("16.90"))) }
    var porEstacion: (Int) -> List<PrecioPorEstacionDto> = { listOf(precioDeEstacion(1, "E01"), precioDeEstacion(2, "E02")) }
    var deHistorial: (Int, Int?) -> List<PrecioHistorialDto> = { _, _ -> emptyList() }
    var precio: (Int, PrecioRequest) -> ProductoDto = { id, s -> ProductoDto(id, "G90", "Gasohol 90", s.precio) }
    val precios = mutableListOf<Pair<Int, PrecioRequest>>()
    val historiales = mutableListOf<Pair<Int, Int?>>()

    override suspend fun combustibles(tipo: String, soloActivos: Boolean) = productos()
    override suspend fun preciosPorEstacion(productoId: Int) = porEstacion(productoId)
    override suspend fun historial(productoId: Int, estacionId: Int?): List<PrecioHistorialDto> {
        historiales += productoId to estacionId
        return deHistorial(productoId, estacionId)
    }
    override suspend fun cambiarPrecio(productoId: Int, solicitud: PrecioRequest): ProductoDto {
        precios += productoId to solicitud
        return precio(productoId, solicitud)
    }
}

/** Bloqueo de estaciones simulado. */
class EstacionesApiFalsa : EstacionesApi {
    var bloqueo: (Int, BloqueoRequest) -> EstacionDto = { id, s -> EstacionDto(id, "Los Olivos", s.bloquear, s.motivo) }
    val bloqueos = mutableListOf<Pair<Int, BloqueoRequest>>()
    override suspend fun bloqueo(estacionId: Int, solicitud: BloqueoRequest): EstacionDto {
        bloqueos += estacionId to solicitud
        return bloqueo.invoke(estacionId, solicitud)
    }
}

fun precioDeEstacion(id: Int, codigo: String, precio: String = "16.90", origen: String = "ESTACION") =
    PrecioPorEstacionDto(id, codigo, "Sede $codigo", BigDecimal(precio), "2026-11-19T06:10:00-05:00", origen)

fun precioHistorico(precio: String, desde: String, vigente: Boolean = false) =
    PrecioHistorialDto(BigDecimal(precio), desde, if (vigente) null else desde, vigente, 1)

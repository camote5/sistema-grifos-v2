package com.tecsup.grifo.movil.prueba

import com.tecsup.grifo.movil.datos.remoto.BloqueoRequest
import com.tecsup.grifo.movil.datos.remoto.ComprobantesEnVivoDto
import com.tecsup.grifo.movil.datos.remoto.EstacionDto
import com.tecsup.grifo.movil.datos.remoto.EstacionEnVivoDto
import com.tecsup.grifo.movil.datos.remoto.HoyDto
import com.tecsup.grifo.movil.datos.remoto.MonitoreoApi
import com.tecsup.grifo.movil.datos.remoto.PrecioRequest
import com.tecsup.grifo.movil.datos.remoto.ProductoDto
import com.tecsup.grifo.movil.datos.remoto.ResumenEjecutivoDto
import com.tecsup.grifo.movil.datos.remoto.TanqueEnVivoDto
import java.math.BigDecimal

/** API de monitoreo simulada: cada prueba decide qué responde y guarda lo que recibió. */
class MonitoreoApiFalsa : MonitoreoApi {
    var resumen: () -> ResumenEjecutivoDto = { resumenDePrueba() }
    var estacion: (Int) -> EstacionEnVivoDto = { estacionDePrueba(it) }
    var precio: (Int, PrecioRequest) -> ProductoDto = { id, s -> ProductoDto(id, "G90", "Gasohol 90", s.precio) }
    var bloqueo: (Int, BloqueoRequest) -> EstacionDto = { id, s -> EstacionDto(id, "Los Olivos", s.bloquear, s.motivo) }
    val precios = mutableListOf<Pair<Int, PrecioRequest>>()
    val bloqueos = mutableListOf<Pair<Int, BloqueoRequest>>()
    var consultasDeResumen = 0

    override suspend fun resumen(): ResumenEjecutivoDto { consultasDeResumen++; return resumen.invoke() }
    override suspend fun estacion(id: Int) = estacion.invoke(id)
    override suspend fun combustibles(tipo: String, soloActivos: Boolean) =
        listOf(ProductoDto(1, "G90", "Gasohol 90", BigDecimal("16.90")))
    override suspend fun cambiarPrecio(productoId: Int, solicitud: PrecioRequest): ProductoDto {
        precios += productoId to solicitud
        return precio(productoId, solicitud)
    }
    override suspend fun bloqueo(estacionId: Int, solicitud: BloqueoRequest): EstacionDto {
        bloqueos += estacionId to solicitud
        return bloqueo.invoke(estacionId, solicitud)
    }
}

fun estacionDePrueba(id: Int = 1, bloqueada: Boolean = false) = EstacionEnVivoDto(
    estacionId = id, codigo = "EST-00$id", nombre = "Los Olivos", bloqueada = bloqueada,
    bloqueoMotivo = if (bloqueada) "Fuga" else null,
    hoy = HoyDto(42, BigDecimal("18450.00"), BigDecimal("1024.800"), mapOf("EFECTIVO" to BigDecimal("8302.50")),
        BigDecimal("16400.00"), BigDecimal("12.5"), "2026-10-20T10:42:08-05:00"),
    islas = emptyList(), cajasAbiertas = emptyList(), cajasPorCerrar = 0,
    tanques = listOf(TanqueEnVivoDto(1, "TQ-90", "Gasohol 90", BigDecimal("3600.000"), BigDecimal("5000.000"),
        BigDecimal("72.0"), "NORMAL")),
    ultimasVentas = emptyList(), comprobantes = ComprobantesEnVivoDto(0, 0), alertas = emptyList(),
    actualizadoEn = "2026-10-20T10:42:08-05:00")

fun resumenDePrueba() = ResumenEjecutivoDto(
    fecha = "2026-10-20", estaciones = 1, estacionesBloqueadas = 0, islasActivas = 4, islas = 4, ventas = 42,
    total = BigDecimal("18450.00"), galones = BigDecimal("1024.800"), porMedioDePago = emptyMap(),
    ayerMismaHora = BigDecimal("16400.00"), variacion = BigDecimal("12.5"), alertas = 0,
    detalle = listOf(estacionDePrueba()), actualizadoEn = "2026-10-20T10:42:08-05:00")

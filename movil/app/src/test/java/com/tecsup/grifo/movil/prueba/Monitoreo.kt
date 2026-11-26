package com.tecsup.grifo.movil.prueba

import com.tecsup.grifo.movil.datos.remoto.dto.ComprobantesEnVivoDto
import com.tecsup.grifo.movil.datos.remoto.dto.EstacionEnVivoDto
import com.tecsup.grifo.movil.datos.remoto.dto.HoyDto
import com.tecsup.grifo.movil.datos.remoto.MonitoreoApi
import com.tecsup.grifo.movil.datos.remoto.dto.ResumenEjecutivoDto
import com.tecsup.grifo.movil.datos.remoto.dto.TanqueEnVivoDto
import java.math.BigDecimal

/** API de monitoreo simulada: cada prueba decide qué responde. */
class MonitoreoApiFalsa : MonitoreoApi {
    var resumen: () -> ResumenEjecutivoDto = { resumenDePrueba() }
    var estacion: (Int) -> EstacionEnVivoDto = { estacionDePrueba(it) }
    var consultasDeResumen = 0

    override suspend fun resumen(): ResumenEjecutivoDto { consultasDeResumen++; return resumen.invoke() }
    override suspend fun estacion(id: Int) = estacion.invoke(id)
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

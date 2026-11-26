package com.tecsup.grifo.movil.prueba

import com.tecsup.grifo.movil.datos.remoto.dto.CajaAbiertaDto
import com.tecsup.grifo.movil.datos.remoto.dto.ComprobantesEnVivoDto
import com.tecsup.grifo.movil.datos.remoto.dto.EstacionEnVivoDto
import com.tecsup.grifo.movil.datos.remoto.dto.HoyDto
import com.tecsup.grifo.movil.datos.remoto.MonitoreoApi
import com.tecsup.grifo.movil.datos.remoto.dto.ResumenEjecutivoDto
import com.tecsup.grifo.movil.datos.remoto.dto.TanqueEnVivoDto
import com.tecsup.grifo.movil.datos.remoto.dto.VentaRecienteDto
import com.tecsup.grifo.movil.datos.remoto.dto.VolumenDto
import java.math.BigDecimal

/** API de monitoreo simulada: cada prueba decide qué responde. */
class MonitoreoApiFalsa : MonitoreoApi {
    var resumen: () -> ResumenEjecutivoDto = { resumenDePrueba() }
    var estacion: (Int) -> EstacionEnVivoDto = { estacionDePrueba(it) }
    var consultasDeResumen = 0

    override suspend fun resumen(): ResumenEjecutivoDto { consultasDeResumen++; return resumen.invoke() }
    /** Si una prueba la pone, la consulta de estación espera a que se complete. */
    var compuerta: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    var consultasDeEstacion = 0

    override suspend fun estacion(id: Int): EstacionEnVivoDto {
        consultasDeEstacion++
        compuerta?.await()
        return estacion.invoke(id)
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

/** Una estación con ventas de hoy y las cajas abiertas que se indiquen. */
fun estacionConVentas(
    id: Int, codigo: String, total: String, ventas: Long = 10, cajas: Int = 1, bloqueada: Boolean = false,
    motivo: String? = null, variacion: String? = "5.0", alertas: List<String> = emptyList(),
    ventasRecientes: List<VentaRecienteDto> = emptyList(), medios: Map<String, BigDecimal> = emptyMap(),
) = estacionDePrueba(id).copy(ultimasVentas = ventasRecientes,
    codigo = codigo, nombre = "Sede $codigo", bloqueada = bloqueada, bloqueoMotivo = motivo, alertas = alertas,
    hoy = HoyDto(ventas, BigDecimal(total), BigDecimal("100.000"), medios, null, variacion?.let { BigDecimal(it) },
        "2026-10-20T10:42:08-05:00", listOf(VolumenDto("GAL", BigDecimal("100.00")))),
    cajasAbiertas = List(cajas) { CajaAbiertaDto(it, "Operador $it", "2026-10-20T06:00:00-05:00", null, null, 3, BigDecimal("50.00"), BigDecimal("50.00")) },
)

/** Dos sedes: E01 con S/ 9,000 y 3 cajas; E02 con S/ 4,000 y 2 cajas. Los totales del resumen son su suma. */
fun resumenConDosSedes(e1: EstacionEnVivoDto = estacionConVentas(1, "E01", "9000.00", 30, 3),
    e2: EstacionEnVivoDto = estacionConVentas(2, "E02", "4000.00", 12, 2), variacion: String? = "4.8",
    alertas: Long = 0) = resumenDePrueba().copy(
    estaciones = 2, ventas = e1.hoy.ventas + e2.hoy.ventas, total = BigDecimal("13000.00"),
    porMedioDePago = mapOf("EFECTIVO" to BigDecimal("6500.00"), "TARJETA" to BigDecimal("3900.00"), "BILLETERA" to BigDecimal("2600.00")),
    variacion = variacion?.let { BigDecimal(it) }, alertas = alertas, detalle = listOf(e1, e2),
    estacionesBloqueadas = listOf(e1, e2).count { it.bloqueada }.toLong(),
    volumenes = listOf(VolumenDto("GAL", BigDecimal("200.00"))),
)

fun ventaReciente(id: Long, hora: String, total: String, medio: String = "EFECTIVO", anulada: Boolean = false) = VentaRecienteDto(
    id, "2026-10-20T$hora-05:00", "I1", "Juan Isla", "Gasohol 90", BigDecimal("5.0"), BigDecimal(total), medio,
    "B001-$id", "ACEPTADO", if (anulada) "ANULADA" else "COMPLETADA")

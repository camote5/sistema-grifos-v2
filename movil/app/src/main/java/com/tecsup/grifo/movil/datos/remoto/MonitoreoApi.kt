package com.tecsup.grifo.movil.datos.remoto

import java.math.BigDecimal
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/** Lo que la app del dueño pide a la API (docs/v2/backend.md 4.8). Los montos llegan como BigDecimal. */
interface MonitoreoApi {

    @GET("api/v1/monitoreo/resumen")
    suspend fun resumen(): ResumenEjecutivoDto

    @GET("api/v1/monitoreo/estaciones/{id}")
    suspend fun estacion(@Path("id") id: Int): EstacionEnVivoDto

    @GET("api/v1/productos")
    suspend fun combustibles(
        @Query("tipo") tipo: String = "COMBUSTIBLE",
        @Query("soloActivos") soloActivos: Boolean = true,
    ): List<ProductoDto>

    @PUT("api/v1/productos/{id}/precio")
    suspend fun cambiarPrecio(@Path("id") productoId: Int, @Body solicitud: PrecioRequest): ProductoDto

    @POST("api/v1/estaciones/{id}/bloqueo")
    suspend fun bloqueo(@Path("id") estacionId: Int, @Body solicitud: BloqueoRequest): EstacionDto
}

data class ResumenEjecutivoDto(
    val fecha: String,
    val estaciones: Long,
    val estacionesBloqueadas: Long,
    val islasActivas: Long,
    val islas: Long,
    val ventas: Long,
    val total: BigDecimal,
    val galones: BigDecimal,
    val porMedioDePago: Map<String, BigDecimal>,
    val ayerMismaHora: BigDecimal?,
    val variacion: BigDecimal?,
    val alertas: Long,
    val detalle: List<EstacionEnVivoDto>,
    val actualizadoEn: String,
    /** Lo vendido por unidad: galones y m³ no se suman. Null si la API es anterior al desglose. */
    val volumenes: List<VolumenDto>? = null,
)

/** Cantidad en una unidad de venta: GAL, L o M3. */
data class VolumenDto(val unidad: String, val cantidad: BigDecimal)

data class EstacionEnVivoDto(
    val estacionId: Int,
    val codigo: String,
    val nombre: String,
    val bloqueada: Boolean,
    val bloqueoMotivo: String?,
    val hoy: HoyDto,
    val islas: List<IslaEnVivoDto>,
    val cajasAbiertas: List<CajaAbiertaDto>,
    val cajasPorCerrar: Long,
    val tanques: List<TanqueEnVivoDto>,
    val ultimasVentas: List<VentaRecienteDto>,
    val comprobantes: ComprobantesEnVivoDto,
    val alertas: List<String>,
    val actualizadoEn: String,
)

data class HoyDto(
    val ventas: Long,
    val total: BigDecimal,
    val galones: BigDecimal,
    val porMedioDePago: Map<String, BigDecimal>,
    val ayerMismaHora: BigDecimal?,
    val variacion: BigDecimal?,
    val ultimaVenta: String?,
    val volumenes: List<VolumenDto>? = null,
)

data class IslaEnVivoDto(
    val islaId: Int,
    val codigo: String,
    val nombre: String,
    val activa: Boolean,
    val surtidores: Long,
    val surtidoresOperativos: Long,
    val operadores: List<String>,
    val total: BigDecimal,
    val galones: BigDecimal,
)

data class CajaAbiertaDto(
    val cajaId: Int,
    val operadorNombre: String,
    val desde: String,
    val turno: String?,
    val terminalActual: String?,
    val ventas: Long,
    val total: BigDecimal,
    val efectivoEsperado: BigDecimal,
)

data class TanqueEnVivoDto(
    val tanqueId: Int,
    val tanque: String,
    val producto: String,
    val stockGal: BigDecimal,
    val capacidadGal: BigDecimal,
    val porcentaje: BigDecimal,
    val nivel: String,
    /** Unidad del combustible del tanque (GAL, L o M3); stock y capacidad van en ella. */
    val unidad: String? = null,
)

data class VentaRecienteDto(
    val ventaId: Long,
    val fechaHora: String,
    val isla: String?,
    val operador: String,
    val productos: String?,
    val galones: BigDecimal?,
    val total: BigDecimal,
    val medioPago: String?,
    val comprobante: String?,
    val estadoComprobante: String?,
    val estado: String,
)

data class ComprobantesEnVivoDto(val enCola: Long, val rechazadosHoy: Long)

data class ProductoDto(val id: Int, val codigo: String, val nombre: String, val precioVigente: BigDecimal?,
    val unidad: String? = null)

data class PrecioRequest(val precio: BigDecimal)

data class BloqueoRequest(val bloquear: Boolean, val motivo: String?)

data class EstacionDto(val id: Int, val nombre: String, val bloqueada: Boolean, val bloqueoMotivo: String?)

package com.tecsup.grifo.movil.datos

import com.tecsup.grifo.movil.datos.local.AlmacenSesion
import com.tecsup.grifo.movil.datos.remoto.IslaApi
import com.tecsup.grifo.movil.datos.remoto.MangueraDto
import java.io.IOException
import retrofit2.HttpException

/** Por qué no se pudieron cargar los datos de la API. */
enum class ErrorCarga { SESION_VENCIDA, SIN_CONEXION, DESCONOCIDO }

sealed interface Resultado<out T> {
    data class Exito<T>(val datos: T) : Resultado<T>
    data class Fallo(val error: ErrorCarga) : Resultado<Nothing>
}

/** Un surtidor que el playero puede elegir, con los combustibles que despachan sus mangueras. */
data class SurtidorDisponible(val id: Int, val codigo: String, val productos: List<String>, val mangueras: List<MangueraDto>)

data class IslaDisponible(val id: Int, val codigo: String, val nombre: String, val surtidores: List<SurtidorDisponible>)

/** Elección del puesto de trabajo del playero (GRIFO-36). */
class PuestoRepository(private val api: IslaApi, private val almacen: AlmacenSesion) {

    /** Islas activas con sus surtidores activos; solo cuentan las mangueras activas. */
    suspend fun islasDisponibles(): Resultado<List<IslaDisponible>> = llamar {
        api.listarIslas().filter { it.activo }.map { isla ->
            IslaDisponible(isla.id, isla.codigo, isla.nombre, isla.surtidores.filter { it.activo }.map { surtidor ->
                val mangueras = surtidor.mangueras.filter { it.activo }.sortedBy { it.numero }
                SurtidorDisponible(surtidor.id, surtidor.codigo, mangueras.map { it.productoNombre }.distinct(), mangueras)
            })
        }.filter { it.surtidores.isNotEmpty() }
    }

    suspend fun puestoActual(): PuestoTrabajo? = almacen.leerPuesto()

    suspend fun elegir(isla: IslaDisponible, surtidor: SurtidorDisponible) =
        almacen.guardarPuesto(PuestoTrabajo(isla.id, isla.codigo, isla.nombre, surtidor.id, surtidor.codigo))

    /** 401: el token venció en el servidor, así que también se borra la sesión del dispositivo. */
    private suspend fun <T> llamar(bloque: suspend () -> T): Resultado<T> = try {
        Resultado.Exito(bloque())
    } catch (error: HttpException) {
        if (error.code() == 401) {
            almacen.borrar()
            Resultado.Fallo(ErrorCarga.SESION_VENCIDA)
        } else {
            Resultado.Fallo(ErrorCarga.DESCONOCIDO)
        }
    } catch (error: IOException) {
        Resultado.Fallo(ErrorCarga.SIN_CONEXION)
    }
}

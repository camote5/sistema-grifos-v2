package com.tecsup.grifo.movil.datos

import com.tecsup.grifo.movil.datos.local.AlmacenSesion
import com.tecsup.grifo.movil.datos.remoto.AuthApi
import com.tecsup.grifo.movil.datos.remoto.LoginRequest
import java.io.IOException
import retrofit2.HttpException

/** Por qué no se pudo entrar. La pantalla lo convierte en un texto de strings.xml. */
enum class ErrorAcceso { CREDENCIALES, ROL_NO_PERMITIDO, SIN_CONEXION, DESCONOCIDO }

sealed interface ResultadoAcceso {
    data class Exito(val sesion: Sesion) : ResultadoAcceso
    data class Fallo(val error: ErrorAcceso) : ResultadoAcceso
}

/**
 * Inicio y cierre de sesión de la app del dueño (v2). La API valida las credenciales; aquí se
 * guarda la sesión en el dispositivo para no pedirlas cada vez que se abre la app.
 */
class AuthRepository(
    private val api: AuthApi,
    private val almacen: AlmacenSesion,
    private val control: ControlDeSesion = ControlDeSesion(),
    private val reloj: () -> Long = System::currentTimeMillis,
) {

    suspend fun iniciarSesion(username: String, password: String): ResultadoAcceso {
        val respuesta = try {
            api.iniciarSesion(LoginRequest(username.trim(), password))
        } catch (error: HttpException) {
            return ResultadoAcceso.Fallo(if (error.code() == 401) ErrorAcceso.CREDENCIALES else ErrorAcceso.DESCONOCIDO)
        } catch (error: IOException) {
            return ResultadoAcceso.Fallo(ErrorAcceso.SIN_CONEXION)
        }
        if (respuesta.usuario.rol !in ROLES_DE_LA_APP) {
            return ResultadoAcceso.Fallo(ErrorAcceso.ROL_NO_PERMITIDO)
        }
        val sesion = Sesion(respuesta.token, respuesta.usuario.username, respuesta.usuario.rol,
            reloj() + respuesta.expiraEnSegundos * 1000, respuesta.usuario.nombre ?: respuesta.usuario.username)
        almacen.guardar(sesion)
        control.alIniciarSesion()
        return ResultadoAcceso.Exito(sesion)
    }

    /** La sesión guardada, si sigue vigente. Una vencida se borra. */
    suspend fun sesionVigente(): Sesion? {
        val sesion = almacen.leer() ?: return null
        if (!sesion.estaVigente(reloj())) {
            almacen.borrar()
            return null
        }
        return sesion
    }

    suspend fun cerrarSesion() {
        control.alCerrarSesion()
        almacen.borrar()
    }

    companion object {
        /** La app es del dueño; el administrador también puede usarla. El operador vende en la web. */
        val ROLES_DE_LA_APP = setOf("DUENO", "ADMIN")
    }
}

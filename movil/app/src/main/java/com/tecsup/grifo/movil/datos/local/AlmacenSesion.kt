package com.tecsup.grifo.movil.datos.local

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.tecsup.grifo.movil.datos.PuestoTrabajo
import com.tecsup.grifo.movil.datos.Sesion
import kotlinx.coroutines.flow.first

/** Dónde se guarda la sesión. Interfaz para poder usar uno en memoria en las pruebas. */
interface AlmacenSesion {
    suspend fun leer(): Sesion?
    suspend fun guardar(sesion: Sesion)

    /** Borra la sesión y todo lo que depende de ella, como el puesto de trabajo. */
    suspend fun borrar()

    suspend fun leerPuesto(): PuestoTrabajo?
    suspend fun guardarPuesto(puesto: PuestoTrabajo)
}

private val Context.sesionDataStore by preferencesDataStore(name = "sesion")

/** Sesión y puesto en DataStore: sobreviven al cierre de la app y se borran al cerrar sesión. */
class DataStoreAlmacenSesion(private val contexto: Context) : AlmacenSesion {

    private object Claves {
        val TOKEN = stringPreferencesKey("token")
        val USUARIO = stringPreferencesKey("username")
        val ROL = stringPreferencesKey("rol")
        val EXPIRA = longPreferencesKey("expira_en")
        val ISLA_ID = intPreferencesKey("isla_id")
        val ISLA_CODIGO = stringPreferencesKey("isla_codigo")
        val ISLA_NOMBRE = stringPreferencesKey("isla_nombre")
        val SURTIDOR_ID = intPreferencesKey("surtidor_id")
        val SURTIDOR_CODIGO = stringPreferencesKey("surtidor_codigo")
    }

    override suspend fun leer(): Sesion? {
        val datos = contexto.sesionDataStore.data.first()
        val token = datos[Claves.TOKEN] ?: return null
        return Sesion(token, datos[Claves.USUARIO].orEmpty(), datos[Claves.ROL].orEmpty(), datos[Claves.EXPIRA] ?: 0)
    }

    override suspend fun guardar(sesion: Sesion) {
        contexto.sesionDataStore.edit {
            it[Claves.TOKEN] = sesion.token
            it[Claves.USUARIO] = sesion.username
            it[Claves.ROL] = sesion.rol
            it[Claves.EXPIRA] = sesion.expiraEnMillis
        }
    }

    override suspend fun borrar() {
        contexto.sesionDataStore.edit { it.clear() }
    }

    override suspend fun leerPuesto(): PuestoTrabajo? {
        val datos = contexto.sesionDataStore.data.first()
        val islaId = datos[Claves.ISLA_ID] ?: return null
        val surtidorId = datos[Claves.SURTIDOR_ID] ?: return null
        return PuestoTrabajo(islaId, datos[Claves.ISLA_CODIGO].orEmpty(), datos[Claves.ISLA_NOMBRE].orEmpty(),
            surtidorId, datos[Claves.SURTIDOR_CODIGO].orEmpty())
    }

    override suspend fun guardarPuesto(puesto: PuestoTrabajo) {
        contexto.sesionDataStore.edit {
            it[Claves.ISLA_ID] = puesto.islaId
            it[Claves.ISLA_CODIGO] = puesto.islaCodigo
            it[Claves.ISLA_NOMBRE] = puesto.islaNombre
            it[Claves.SURTIDOR_ID] = puesto.surtidorId
            it[Claves.SURTIDOR_CODIGO] = puesto.surtidorCodigo
        }
    }
}

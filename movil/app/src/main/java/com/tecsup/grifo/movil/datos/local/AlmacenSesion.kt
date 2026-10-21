package com.tecsup.grifo.movil.datos.local

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.tecsup.grifo.movil.datos.Sesion
import kotlinx.coroutines.flow.first

/** Dónde se guarda la sesión. Interfaz para poder usar uno en memoria en las pruebas. */
interface AlmacenSesion {
    suspend fun leer(): Sesion?
    suspend fun guardar(sesion: Sesion)
    suspend fun borrar()
}

private val Context.sesionDataStore by preferencesDataStore(name = "sesion")

/** Sesión en DataStore: sobrevive al cierre de la app y se borra al cerrar sesión. */
class DataStoreAlmacenSesion(private val contexto: Context) : AlmacenSesion {

    private object Claves {
        val TOKEN = stringPreferencesKey("token")
        val USUARIO = stringPreferencesKey("username")
        val NOMBRE = stringPreferencesKey("nombre")
        val ROL = stringPreferencesKey("rol")
        val EXPIRA = longPreferencesKey("expira_en")
    }

    override suspend fun leer(): Sesion? {
        val datos = contexto.sesionDataStore.data.first()
        val token = datos[Claves.TOKEN] ?: return null
        val usuario = datos[Claves.USUARIO].orEmpty()
        return Sesion(token, usuario, datos[Claves.ROL].orEmpty(), datos[Claves.EXPIRA] ?: 0,
            datos[Claves.NOMBRE] ?: usuario)
    }

    override suspend fun guardar(sesion: Sesion) {
        contexto.sesionDataStore.edit {
            it[Claves.TOKEN] = sesion.token
            it[Claves.USUARIO] = sesion.username
            it[Claves.NOMBRE] = sesion.nombre
            it[Claves.ROL] = sesion.rol
            it[Claves.EXPIRA] = sesion.expiraEnMillis
        }
    }

    override suspend fun borrar() {
        contexto.sesionDataStore.edit { it.clear() }
    }
}

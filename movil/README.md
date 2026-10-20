# movil/ — App de playeros (Kotlin)

Responsable: **Mia Castillo** (Móvil)

Kotlin · Jetpack Compose · minSdk 26 · targetSdk 37 · compileSdk 37

## Importante

Abre **esta carpeta** (`movil/`) en Android Studio, no la raíz del repositorio.
Gradle necesita que la raíz del proyecto sea esta.

La ruta del proyecto no debe tener tildes ni caracteres especiales (por ejemplo,
`C:\Users\Mía\...`), o la sincronización de Gradle falla. Clónalo en una ruta
simple como `C:\proyectos\`.

## Levantarlo

1. Android Studio → *Open* → seleccionar `movil/`
2. Esperar la sincronización de Gradle
3. Elegir un emulador o un dispositivo real con Android 8.0 (API 26) o superior y ▶️

Para compilar desde la terminal: `./gradlew assembleDebug testDebugUnitTest`

## Conectarse a la API

La URL sale de `BuildConfig.API_BASE_URL`. Por defecto es `http://10.0.2.2:8080/`, que en el
emulador es tu PC. Para cambiarla, agrega a `local.properties` (no se sube):

```properties
api.base.url=http://192.168.1.50:8080/
```

**Android 17 (API 37) y la red local:** desde esta versión, una app necesita el permiso
`ACCESS_LOCAL_NETWORK` para conectarse a la PC o a otra máquina de la red. La versión de
desarrollo lo declara (`app/src/debug/AndroidManifest.xml`) y lo pide al abrir la app: hay que
tocar **Permitir**. Si se negó, se concede con
`adb shell pm grant com.tecsup.grifo.movil android.permission.ACCESS_LOCAL_NETWORK`. Sin él, el
login responde "No se pudo conectar con el servidor". La versión final no lo pide porque la API
desplegada estará en internet.

Usuario de prueba: un usuario con rol **PLAYERO** creado con `POST /api/v1/auth/registro`. Para
registrar despachos debe estar vinculado a un trabajador (`usuario.trabajador_id`); hasta que llegue
GRIFO-58, el vínculo se hace por SQL en la base local.

## Estado

- GRIFO-15 (proyecto base): hecho. Compose, Material 3, Retrofit, OkHttp y corrutinas.
- GRIFO-21 (inicio de sesión): el playero entra con su usuario de la API; la sesión se guarda en
  el dispositivo (DataStore) y vence con el token. Solo entra el rol PLAYERO. Navegación con
  rutas tipadas (`navegacion/`), MVVM e inyección manual (`di/Contenedor.kt`).
- GRIFO-35 (navegación): tras el acceso, tres secciones con barra inferior: **Turno**,
  **Despachos** y **Cuenta** (usuario, rol y cierre de sesión). Cada sección conserva su estado al
  cambiar de pestaña; Atrás desde cualquier sección vuelve a Turno y desde Turno sale de la app.
- GRIFO-36 (isla y surtidor): desde Turno, el playero elige dónde trabaja entre las islas y
  surtidores **activos** de la API, cada uno con los combustibles de sus mangueras activas. La
  elección queda guardada como su puesto y se borra al cerrar sesión. Las llamadas a la API
  llevan el token (`TokenInterceptor`); si responde 401, la sesión se cierra y se pide entrar.
- GRIFO-38 (despachos): en Despachos, el playero elige la manguera de su surtidor y escribe los
  galones; la API pone el precio vigente, calcula el monto y la app muestra la confirmación y los
  despachos de hoy en ese surtidor. Cada despacho lleva un `uuidDispositivo`: si la red falla,
  **Reintentar reusa el mismo uuid** y la API no lo duplica. Si la API lo rechaza (por ejemplo,
  usuario sin trabajador vinculado), se muestra su motivo. Guardar sin señal y sincronizar
  después es GRIFO-39 y GRIFO-40.

## Pruebas

`./gradlew testDebugUnitTest`: las pruebas de repositorios y ViewModels usan dobles en memoria
(`prueba/Dobles.kt`, `prueba/Islas.kt`) en vez de la API y DataStore, así que no necesitan emulador.

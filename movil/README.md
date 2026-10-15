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

## Estado

- GRIFO-15 (proyecto base): hecho. Compose, Material 3, Retrofit, OkHttp y corrutinas.
- Pendiente: la URL de la API por `BuildConfig` (`api.base.url` en `local.properties`)
  se implementa junto con el login (GRIFO-21). En el emulador, `localhost` de tu PC
  es `10.0.2.2`.

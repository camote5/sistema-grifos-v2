# AGENTS.md — movil/ (Kotlin + Jetpack Compose)

Reglas comunes en [`../AGENTS.md`](../AGENTS.md). Detalle en la sección 7 de
[`../docs/estandar-codigo.md`](../docs/estandar-codigo.md).

**Dueña:** Mia Castillo · Kotlin 2.2 · Compose · AGP 9.3 · minSdk 26 · compileSdk 37 ·
paquete `com.tecsup.grifo.movil`

## Arquitectura

- **Una sola `MainActivity`.** Cada pantalla es un `@Composable`; se navega con Navigation Compose
  y rutas tipadas. **No uses Fragments.**
- **MVVM con flujo unidireccional:** el ViewModel expone `StateFlow<XxxUiState>`, la pantalla lo
  dibuja y le envía eventos llamando funciones del ViewModel.
- **El Repository es la única puerta a los datos** (Retrofit para la API, Room para lo local).
- Casos de uso solo cuando una lógica se repite entre ViewModels.

## Estructura y nombres

```
navegacion/     ui/<pantalla>/XxxScreen.kt · XxxViewModel.kt · XxxUiState.kt
ui/theme/       ui/componentes/
datos/remoto/   XxxApi (Retrofit) y DTOs
datos/local/    XxxEntity y DAOs (Room)
datos/          XxxRepository
di/
```

## Reglas

- Composables sin estado propio cuando se pueda; `@Preview` en cada pantalla.
- Corrutinas en `viewModelScope`. Nunca `GlobalScope`.
- Textos al usuario en `strings.xml`. Versiones de librerías en `gradle/libs.versions.toml`.
- La URL de la API sale de `BuildConfig` (`api.base.url` en `local.properties`).
  En el emulador, la PC es `10.0.2.2`. Con API 37, la red local exige el permiso
  `ACCESS_LOCAL_NETWORK`: solo en `src/debug/`, nunca en el manifiesto principal.
- **No subas `local.properties`.**
- **`gradlew` necesita permiso de ejecución.** Desde Windows:
  `git update-index --chmod=+x movil/gradlew`.
- GRIFO-40: cada despacho lleva un `uuid_dispositivo` generado en la app; reenviarlo es seguro
  porque la base rechaza los repetidos.

## Probar

```bash
./gradlew assembleDebug testDebugUnitTest
```

Abre `movil/` en Android Studio, no la raíz del repositorio.

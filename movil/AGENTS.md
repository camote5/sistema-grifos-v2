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
- **El Repository es la única puerta a los datos** (Retrofit para la API, DataStore para la sesión).
- Casos de uso solo cuando una lógica se repite entre ViewModels.

## Estructura y nombres

```
navegacion/     ui/<pantalla>/XxxScreen.kt · XxxViewModel.kt · XxxUiState.kt
ui/theme/       ui/componentes/   (tema, cabecera oscura, tarjetas, gráficos con Canvas)
datos/remoto/   XxxApi (Retrofit) y DTOs
datos/local/    sesión en DataStore
datos/          XxxRepository
di/
```

## Reglas

- Composables sin estado propio cuando se pueda; `@Preview` en cada pantalla.
- Corrutinas en `viewModelScope`. Nunca `GlobalScope`.
- Textos al usuario en `strings.xml`. Versiones de librerías en `gradle/libs.versions.toml`.
- La URL de la API sale de `BuildConfig` (`api.base.url` en `local.properties`).
  En el emulador, la PC es `10.0.2.2`. Con un celular por USB: `adb reverse tcp:8081 tcp:8081` y
  `api.base.url=http://localhost:8081/` (la configuración de red solo permite HTTP a `10.0.2.2` y `localhost`). Con API 37, la red local exige el permiso
  `ACCESS_LOCAL_NETWORK`: solo en `src/debug/`, nunca en el manifiesto principal.
- **No subas `local.properties`.**
- **`gradlew` necesita permiso de ejecución.** Desde Windows:
  `git update-index --chmod=+x movil/gradlew`.
- Barra inferior: Inicio, Ventas, Precios, Emergencia, PetroIA (el asistente). Estaciones y el monitor de una estación se
  abren desde Inicio; Auditoría y Cuenta, desde el menú de perfil de la cabecera. Diseño de referencia:
  `docs/v2/prototipo/movil/*.dc.html`; estado de la app: [`docs/v2/movil.md`](../docs/v2/movil.md).
- Solo se dibuja lo que la API ya entrega: sin cifras inventadas ni pantallas «Próximamente». Los montos son
  `BigDecimal` de la API con el formateador de `ui/componentes/Formato.kt`; la app no calcula montos.
- Ventas: «Hoy» sale del resumen en vivo; Semana, Mes y días pasados, de `ReportesRepository` (`/reportes/*` y
  `/reportes/serie`). Un solo pedido a la vez (el último gana); sin conexión se conservan las cifras anteriores con su
  propio rótulo. La app no suma dinero: el total por día lo da `/reportes/serie/dias` y la variación y el volumen
  anterior por unidad vienen de `comparacion` (solo se dibujan razones y proporciones).
- Inicio, Ventas, Emergencia, Estaciones y Auditoría comparten un solo resumen en memoria (`ResumenCompartido`).
- Precios muestra el último cálculo de ms-precios por combustible (`GET /precios/api/v1/calculos`) y «Mercado hoy» (señales
  del panorama); Ventas → Comparar usa `GET /api/v1/reportes/meses`. Si fallan (404, 5xx…) solo esa parte lo dice. Detalle en
  `docs/v2/movil.md`, «Estadística para decidir».
- Asistente: sobre el chat se dibuja el panorama de precios (`GET /api/v1/precios/panorama`, `PanoramaRepository`):
  tarjeta «Próxima lista» y alertas. 404, 501, cuerpo ilegible, error de red o `disponible=false` son lo mismo: una
  línea «Alertas de precios no disponibles», sin error. El porcentaje de acierto solo se dibuja si la API lo manda. Se
  pide como mucho una vez por minuto y nunca se cancela una carga en curso. La campana de Inicio suma las alertas ALTA.
- Un 401 en cualquier pantalla vuelve al ingreso una sola vez (`ControlDeSesion`).
- v2: la app es del **dueño** (roles DUENO y ADMIN). Solo consulta y hace dos cambios remotos:
  precio y bloqueo de emergencia. No vende ni guarda datos sin conexión.

## Probar

```bash
./gradlew assembleDebug testDebugUnitTest
```

Abre `movil/` en Android Studio, no la raíz del repositorio.

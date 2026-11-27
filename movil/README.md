# movil/ — App del dueño (Kotlin, v2)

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

La URL sale de `BuildConfig.API_BASE_URL`. Por defecto es `http://10.0.2.2:8081/`, que en el
emulador es tu PC. Para cambiarla, agrega a `local.properties` (no se sube):

```properties
api.base.url=http://192.168.1.50:8081/
```

**Contra el centro (todas las sedes).** Desde la reestructuración en celdas (docs/v2/backend.md 4.23) el dueño usa la
app contra el **centro**, que responde las mismas rutas reuniendo todas las sedes: basta con poner su dirección,
por ejemplo `api.base.url=https://<dominio>:10000/` (la dirección de la demo, las rutas y sus reglas están en
[`../despliegue/README.md`](../despliegue/README.md), sección 5). Ingresa con la cuenta del dueño del centro. Apuntando a la API
de una sede, la app sigue funcionando como antes, solo con esa sede.

**Android 17 (API 37) y la red local:** desde esta versión, una app necesita el permiso
`ACCESS_LOCAL_NETWORK` para conectarse a la PC o a otra máquina de la red. La versión de
desarrollo lo declara (`app/src/debug/AndroidManifest.xml`) y lo pide al abrir la app: hay que
tocar **Permitir**. Si se negó, se concede con
`adb shell pm grant com.tecsup.grifo.movil android.permission.ACCESS_LOCAL_NETWORK`. Sin él, el
login responde "No se pudo conectar con el servidor". La versión final no lo pide porque la API
desplegada estará en internet.

Usuario de prueba: una cuenta con rol **DUENO** (o **ADMIN**) creada en el panel, en *Personal*.
Los operadores no usan la app: venden desde la terminal web.

## Qué hace

La app del dueño sigue el prototipo **Sistema-grifos**, en español. Se actualiza sola cada
10 segundos.

- **Resumen:** ingresos consolidados de todas las estaciones contra ayer a la misma hora, su
  reparto por medio de pago y la lista "Mis estaciones" con su alerta principal.
- **Estaciones:** al tocar una se abre su monitor: niveles de combustible con su precio
  (**Cambiar** precio), islas con quién atiende, ventas en vivo y el **bloqueo de emergencia**,
  que detiene las ventas de la estación con un motivo.
- **Tanques:** todos los tanques, los críticos primero.
- **Auditoría:** las últimas ventas de cada estación.
- **Ajustes:** cuenta, servidor y cierre de sesión.

Arquitectura: una sola `MainActivity`, Compose, MVVM con `StateFlow`, rutas tipadas
(`navegacion/`) e inyección manual (`di/Contenedor.kt`). Las pestañas comparten un solo
`ResumenViewModel`, guardado en el grafo de la sesión: al salir se descarta.

## Pruebas

`./gradlew testDebugUnitTest`: 29 pruebas de repositorios y ViewModels con dobles en memoria
(`prueba/Dobles.kt`, `prueba/Monitoreo.kt`), sin emulador.

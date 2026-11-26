# App Android del dueño, rediseño M1 — Base, Inicio, Ventas de hoy, Precios y Emergencia — Implementation Plan

**Fecha:** 26/11/26

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Objetivo:** que la app del dueño (`movil/`) tenga el aspecto y la navegación del prototipo nuevo, con el código
ordenado según su propia convención, usando solo datos que la API ya entrega.

**Arquitectura:** se conserva la capa de datos (Retrofit, sesión en DataStore, `Contenedor`). Cambian el tema, los
componentes comunes, la navegación (barra inferior nueva y menú de perfil) y las pantallas, cada una en su carpeta
`ui/<pantalla>/` con `XxxScreen.kt`, `XxxViewModel.kt`, `XxxUiState.kt` y `@Preview`. Gráficos con `Canvas` de
Compose, sin librería.

**Stack:** Kotlin 2.2, Jetpack Compose (BOM del proyecto), Navigation Compose con rutas tipadas, Retrofit, las
versiones de `gradle/libs.versions.toml` (no se agregan librerías).

**Diseño (decidido por el usuario el 25–26/11/26):** prototipo «GRIFO v2 — Panel del dueño»
(https://claude.ai/artifact/5v3zZgQvxHxjvf7iRn6BSi), copiado en `docs/v2/prototipo/movil/*.dc.html` por la Tarea 0.
Camino elegido: rediseño por partes, ordenando el código al pasar. Colores y estilo: los de los paneles web
(`front/compartido/ui/estilos.css`). Reubicación: Estaciones y su monitor se abren desde Inicio; el bloqueo de
emergencia de una estación pasa a la pestaña Emergencia; Auditoría y Cuenta/Ajustes salen de la barra inferior a un
menú de perfil en la cabecera.

**Partes siguientes (no entran aquí):** M2 estadísticas por período (falta definir de dónde salen los datos); M3
precio de emergencia, «requieren intervención», fuentes y parámetros de `ms-precios` (necesita una ruta del gateway
hacia el servicio); M4 alertas y predicción del asistente (árbol de conocimiento).

## Global Constraints (Restricciones globales)

- Rama `movil/v2-rediseno-m1` desde `develop`. Solo se toca `movil/` y `docs/` (más este plan). Sin push ni PR.
  Commits `V2: …` en minúsculas sin tildes con `Co-Authored-By: Claude Fable 5.2 <noreply@anthropic.com>`.
- Reglas de `movil/AGENTS.md` y `docs/estandar-codigo.md` sección 7: una `MainActivity`, MVVM con `StateFlow<XxxUiState>`,
  el Repository es la única puerta a los datos, textos en `strings.xml`, versiones en `libs.versions.toml`, corrutinas
  en `viewModelScope`, `@Preview` en cada pantalla, sin Fragments.
- **Solo datos que la API ya entrega** (lista en cada tarea). Nada de cifras inventadas ni pantallas «Próximamente»:
  lo que no tiene datos todavía no se dibuja.
- **Dinero:** `BigDecimal` de la API mostrado con el formateador de `ui/componentes/Formato.kt`; la app no calcula
  montos. Los cambios se muestran con el signo y la flecha (▲ ▼) además del color.
- **Colores del prototipo** (tema claro): tinta `#0F172A`, azul de acción `#1D4ED8`, azul suave `#DBEAFE`, fondo
  `#EEF1F5`, tarjeta `#FFFFFF`, borde de tarjeta `#CBD5E1`, borde de control `#64748B`, texto secundario `#334155` /
  `#475569`, verde `#166534` sobre `#DCFCE7`, ámbar `#713F12` sobre `#FDE68A` (borde `#B45309`), rojo de emergencia
  `#B91C1C`, naranja de bajada `#9A3412`. Texto con contraste 4.5:1; estados con texto, no solo color.
- **Tacto:** todo control de 48 dp como mínimo; `contentDescription` en los botones de solo ícono; los gráficos llevan
  una descripción con sus cifras (`semantics { contentDescription = … }`).
- La app sigue siendo de DUENO y ADMIN, sin datos guardados sin conexión.
- Al cerrar cada tarea: `./gradlew assembleDebug testDebugUnitTest` en verde (JDK 21).

## Review Focus (Foco de revisión)

1. Sin conexión o con la API caída al abrir una pestaña → mensaje claro y «Reintentar»; nunca pantalla en blanco ni
   cifras viejas presentadas como actuales. Tareas 3–6.
2. Sesión vencida (401) en cualquier pantalla → vuelve al ingreso una sola vez, sin bucles. Tarea 2.
3. «Cambiar precio» cuando la API responde 409 «Los precios los publica ms-precios» → se muestra ese mensaje tal
   cual y no se reintenta. Tarea 5.
4. Bloquear una estación sin motivo → mensaje y no se envía; desbloquear no pide motivo (la API lo ignora) y solo pide confirmación; doble toque en cualquiera → una sola petición. Tarea 6.
5. Giro de pantalla o volver de segundo plano → la pestaña, la sede elegida y lo escrito se conservan. Tareas 2–6.

---

### Task 0 (Tarea 0): prototipo en el repo y tema

**Files:** Create `docs/v2/prototipo/movil/{Inicio,Estadisticas,Precios,Emergencia,Asistente}.dc.html` (copiar de
`/private/tmp/claude-501/-Users-rufco/f45108a8-e486-4a96-85aa-42f4640233ee/scratchpad/dueno/project/`: `Main.dc.html`
→ `Inicio.dc.html`, los demás con su nombre); Modify `ui/theme/{Color.kt,Theme.kt,Type.kt}`,
`ui/componentes/Componentes.kt` (partir en archivos por pieza si crece); Test los que ya existen.

**Interfaces (Produces):** colores con nombre de uso (`Tinta`, `Accion`, `AccionSuave`, `Fondo`, `Tarjeta`,
`BordeTarjeta`, `BordeControl`, `TextoSecundario`, `Exito`, `ExitoSuave`, `Aviso`, `AvisoSuave`, `AvisoBorde`,
`Peligro`, `Baja`) y componentes en `ui/componentes/`: `CabeceraOscura(titulo, subtitulo?, acciones)`,
`TarjetaGrifo`, `Pastilla(texto, tono)`, `SelectorSegmentado(opciones, elegida, alElegir)`, `Indicador(etiqueta,
valor, detalle, tono)`, `Variacion(valor: BigDecimal?)` (▲/▼ con color y texto), `EstadoDeCarga` (cargando, error
con «Reintentar», vacío), `GraficoDeBarras` y `GraficoDeEscalones` con `Canvas` y descripción accesible.

- [ ] Copiar el prototipo. Tema con los colores de Global Constraints y tipografía con cifras tabulares.
- [ ] Componentes con su `@Preview`. Prueba unitaria de `Variacion` (positivo, negativo, cero, nulo).
- [ ] Commit `V2: tema y componentes de la app del dueno segun el prototipo`.

### Task 1 (Tarea 1): ordenar la capa de datos

**Files:** Modify `datos/remoto/MonitoreoApi.kt` (solo las llamadas de monitoreo), Create `datos/remoto/{ProductosApi.kt,
EstacionesApi.kt}` y `datos/remoto/dto/` con los DTO separados por tema; Create `datos/PreciosRepository.kt`;
Modify `di/Contenedor.kt`; Test `datos/PreciosRepositoryTest.kt`.

**Interfaces (Produces):** `PreciosRepository`: `productos()`, `preciosPorEstacion(productoId)` →
`GET /api/v1/productos/{id}/precios-por-estacion` (`estacionId, estacionCodigo, estacionNombre, precio, vigenteDesde,
origen`), `historial(productoId, estacionId?)` → `GET /api/v1/productos/{id}/precios?estacionId=`,
`cambiarPrecio(productoId, precio)` → `PUT /api/v1/productos/{id}/precio` (ya existía). Errores de la API como un
tipo propio con el mensaje (`detail`) y el código HTTP.

- [ ] Prueba que falla con el servidor falso que ya usan las pruebas del proyecto: precios por estación, historial
  filtrado, 409 con su mensaje.
- [ ] Mover sin cambiar comportamiento; las pruebas existentes siguen en verde.
- [ ] Commit `V2: capa de datos de la app ordenada por tema y precios por estacion`.

### Task 2 (Tarea 2): navegación nueva y menú de perfil

**Files:** Modify `navegacion/{Rutas.kt,GrifoNavHost.kt}`; Create `ui/perfil/{PerfilMenu.kt}`; mover
`ui/resumen/EstacionesScreen.kt` a `ui/estaciones/`; Test `navegacion/*`.

- [ ] Barra inferior: Inicio, Ventas, Precios, Emergencia, Asistente (íconos de Material, etiqueta siempre visible,
  la elegida con píldora azul suave). Auditoría, Cuenta y «Cerrar sesión» en el menú de perfil de la cabecera.
- [ ] Estaciones y el monitor de una estación se abren desde Inicio (fuera de la barra).
- [ ] La pestaña elegida y la pila de cada pestaña se conservan al girar y al volver (`saveState`/`restoreState`).
- [ ] Prueba que falla: las cinco secciones y su orden; un 401 lleva al ingreso una sola vez.
- [ ] Commit `V2: navegacion de la app del dueno segun el prototipo`.

### Task 3 (Tarea 3): Inicio

**Files:** Create `ui/inicio/{InicioScreen.kt,InicioViewModel.kt,InicioUiState.kt}`; retirar `ui/resumen/ResumenScreen.kt`
y su ViewModel cuando Inicio los reemplace; Test `ui/inicio/InicioViewModelTest.kt`.

**Interfaces:** Consumes `GET /api/v1/monitoreo/resumen` (`total, ventas, galones, volumenes, variacion,
porMedioDePago, alertas, estacionesBloqueadas, detalle[]` con `hoy`, `cajasAbiertas`, `bloqueada`) y
`PreciosRepository.preciosPorEstacion`.

- [ ] Cabecera oscura con saludo (nombre de la sesión), campana con el número de `alertas` y menú de perfil;
  selector «Todas | E01 | E02…» con las estaciones del resumen (la elección se conserva).
- [ ] Aviso ámbar solo si hay algo real que atender: estación bloqueada (con su motivo) o `alertas` > 0, con enlace a
  Emergencia o a la estación.
- [ ] Cuatro indicadores de hoy: Ventas (S/ y variación frente a ayer a la misma hora), Volumen (por unidad),
  Comprobantes (`ventas`) y Cajas abiertas (por sede).
- [ ] «Precios de hoy» de la sede elegida (o de la primera si es «Todas»), con «Ver todos» → Precios. Tarjeta de cada
  estación con su venta del día → monitor de la estación.
- [ ] Prueba que falla: filtra por sede; variación nula no muestra flecha; error de red → estado de error con
  reintento.
- [ ] Commit `V2: inicio de la app del dueno`.

### Task 4 (Tarea 4): Ventas de hoy

**Files:** Create `ui/ventas/{VentasScreen.kt,VentasViewModel.kt,VentasUiState.kt}`; Test `VentasViewModelTest.kt`.

**Interfaces:** Consumes `GET /api/v1/monitoreo/resumen` (compartido con Inicio: una sola consulta en memoria,
refrescada al entrar y con «deslizar para actualizar»).

- [ ] Título «Ventas de hoy» (los períodos llegan en la M2: no se dibuja un selector que no funciona). Total del día
  con su variación; barras por sede (`detalle[].hoy.total`); barra apilada y leyenda por medio de pago
  (`porMedioDePago`); volumen por unidad; últimas ventas de la sede elegida (`ultimasVentas`).
- [ ] Prueba que falla: porcentajes por medio de pago calculados para el ancho de la barra desde los montos de la
  API (proporción de dibujo, no un monto mostrado); sin ventas → estado vacío.
- [ ] Commit `V2: ventas de hoy en la app del dueno`.

### Task 5 (Tarea 5): Precios

**Files:** Create `ui/precios/{PreciosScreen.kt,PreciosViewModel.kt,PreciosUiState.kt,CambiarPrecioDialogo.kt}`;
Test `PreciosViewModelTest.kt`.

**Interfaces:** Consumes `PreciosRepository` (Tarea 1).

- [ ] Selector de sede; «Precios vigentes» por combustible con su precio, «vigente desde» y pastilla de origen
  (`ESTACION` → «De la sede», `EMPRESA` → «De la empresa»).
- [ ] «Subidas y bajadas · 30 días»: selector de combustible, `GraficoDeEscalones` con el historial de la sede
  (marcas ▲ ▼ con su diferencia tomada de dos precios consecutivos de la API), y variación, mínimo, máximo y número
  de cambios del período. «Últimos cambios» en lista.
- [ ] «Cambiar precio» (lo que ya hacía la app): diálogo con el precio como texto validado (hasta 2 decimales); un
  409 muestra el mensaje de la API y cierra el camino («Los precios los publica ms-precios»).
- [ ] Prueba que falla: historial vacío → «Sin cambios en 30 días»; 409 → mensaje y sin reintento; precio «12,5»
  → se envía `12.50`; «abc» o más de 2 decimales → mensaje sin enviar.
- [ ] Commit `V2: precios por estacion y sus movimientos en la app del dueno`.

### Task 6 (Tarea 6): Emergencia, Asistente y resto de pantallas con el aspecto nuevo

**Files:** Create `ui/emergencia/{EmergenciaScreen.kt,EmergenciaViewModel.kt,EmergenciaUiState.kt}`; Modify
`ui/asistente/*`, `ui/estacion/*`, `ui/estaciones/*`, `ui/auditoria/*` (con su ViewModel y UiState), `ui/cuenta/*`,
`ui/acceso/*`; `movil/AGENTS.md` y `docs/` (estado de la app); Test `EmergenciaViewModelTest.kt`.

**Interfaces:** Consumes `POST /api/v1/estaciones/{id}/bloqueo {bloquear, motivo}` (ya existía) y el resumen.

- [ ] Emergencia: lista de sedes con su estado («Operando» / «Bloqueada: motivo»); «Bloquear estación» y
  «Desbloquear» con diálogo (bloquear: motivo obligatorio; desbloquear: confirmación simple «Las ventas se reanudan en {sede}») y el texto de la consecuencia; el protocolo de bloqueo en pasos.
  (El precio de emergencia llega en la M3: no se dibuja.)
- [ ] Asistente con las burbujas del prototipo (lo que ya responde hoy; sin alertas ni predicción, que son de la M4).
- [ ] Monitor de estación, Estaciones, Auditoría, Cuenta e Ingreso con el tema y los componentes nuevos; cada una con
  ViewModel, UiState y `@Preview`.
- [ ] Prueba que falla: bloquear sin motivo no envía; desbloquear se envía sin motivo; doble toque → una petición; error de la API → su mensaje.
- [ ] Commit `V2: emergencia y resto de pantallas de la app con el aspecto nuevo`.

## Cobertura

| Prototipo | Tarea | Queda para |
|---|---|---|
| 1 · Inicio (indicadores, precios, aviso) | 3 | Gráfico de la semana → M2; aviso de precio retenido → M3 |
| 2 · Estadísticas | 4 (solo hoy) | Períodos, por día y por combustible → M2 |
| 3 · Precios | 5 | Fuentes y desglose planta/flete/margen → M3 |
| 4 · Emergencia | 6 (bloqueo de estación) | Precio de emergencia e intervención → M3 |
| 5 · Asistente | 6 (aspecto) | Alertas y árbol de conocimiento → M4 |
| Orden del código | 1, 2, 6 | — |

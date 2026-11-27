# App Android del dueño, rediseño M4 — Alertas de precios y pronóstico del asistente — Implementation Plan

**Fecha:** 26/11/26

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Objetivo:** que el dueño reciba en su app avisos de cambios anómalos de precio y un pronóstico de la próxima lista
de Petroperú, y que el asistente responda sobre ellos, siempre con cifras calculadas en código.

**Arquitectura:** `ms-precios` calcula el «panorama de precios» (señales con su variación, alertas y el pronóstico
de un árbol de conocimiento de reglas fijas) y lo expone por su ruta interna. La API lo retransmite de solo lectura
(`GET /api/v1/precios/panorama`): la app y la IA solo conocen la API. La IA gana la consulta `precios`; la app dibuja
el panorama en la pestaña Asistente. Ningún componente cambia un precio aquí.

**Stack:** el existente (ms-precios y API: Spring Boot 4.2, Java 25; IA: FastAPI; app: Kotlin + Compose).

**Diseño:** `docs/v2/prototipo/movil/Asistente.dc.html`. Spec de ms-precios:
`docs/superpowers/specs/2026-11-25-ms-precios-design.md`.

## Cambio de alcance (26/11/26, tras la reestructuración en celdas)

Aprobado por el usuario. Desde el PR #45 la app del dueño habla con el **centro** (`central/`, puerta del dueño,
`docs/v2/backend.md` 4.23), no con la API de una sede. Por eso:

- **En esta rama (`movil/v2-rediseno-m4-app`, desde `develop` `0efa57f`) solo se hace la Tarea 3**, y solo se toca
  `movil/` y `docs/`. Las Tareas 0, 1 y 2 quedan como referencia del contrato y **las hace el otro equipo** en
  `precios/`, `central/` e `ia/` (hay un borrador local de la Tarea 0 en la rama `movil/v2-rediseno-m4`, commit
  `01db4a1`, hecho antes del catálogo de combustibles: su migración sería `V6` y el producto de referencia debe
  fijarse por clave, `GASOHOL_REGULAR`).
- **Contrato que consume la app:** `GET /api/v1/precios/panorama` en la misma URL base (el centro, o la API de una
  sede), rol DUENO, con el cuerpo `PanoramaDePrecios` de la Tarea 1 (`disponible`, `consultadoEn`, `desactualizado`,
  `generadoEn`, `senales`, `pronostico`, `alertas`). `producto` en una alerta es la clave del catálogo
  (`GASOHOL_REGULAR`…) y `productoDelRango` el nombre para mostrar.
- **Mientras la ruta no exista** (404, 501 o cuerpo ilegible) la app se comporta como con `disponible=false`: una
  línea «Alertas de precios no disponibles», sin tarjetas, sin error en pantalla, y la campana de Inicio queda como hoy.
  Un 401 sigue cerrando la sesión como en el resto de la app.
- Campos desconocidos se ignoran y los que falten se toman como nulos o listas vacías.

## Segundo cambio de alcance (26/11/26, noche)

El usuario decidió hacer también aquí el lado del servidor. La app ya está fusionada (PR #47, `d41fa6f`) y su
contrato manda: lo que sigue debe responder exactamente lo que la app ya lee (`movil/.../dto/PanoramaDto.kt`).
Rama `precios/v2-panorama-de-precios` desde `develop` `d41fa6f`. Sin push ni PR hasta que el usuario lo pida.

- **Tarea 0 (ms-precios):** como está escrita abajo, partiendo del borrador `01db4a1` (rama `movil/v2-rediseno-m4`),
  con estos cambios: la migración es `V6__arbol_de_conocimiento.sql`; el producto de referencia del rango se fija
  por clave del catálogo (`GASOHOL_REGULAR`, y si no existe o no es automático, no hay rango); `Alerta.producto` es
  la clave del catálogo; `Condicion.valorHoy` es **texto ya formateado** (por ejemplo «+4.6 %», «8 días de 7») o
  `null`; las pruebas usan las claves y nombres del catálogo nuevo.
- **Tarea 1 pasa al centro (`central/`), no a `api/`:** `GET /api/v1/precios/panorama` en la puerta del dueño (solo
  DUENO), que lee `GET /api/v1/interno/panorama` de ms-precios con la clave de servicio. Respuesta
  `PanoramaDePrecios` (`disponible`, `consultadoEn`, `desactualizado` + los campos del panorama). Caché de 60 s; si
  ms-precios falla, el último bueno de menos de 10 min con `desactualizado=true`; si no hay, `disponible=false` con
  listas vacías y `pronostico` nulo; sin URL de ms-precios configurada, `disponible=false` sin llamar a nadie. Tiempo
  de espera total menor de 6 s. La URL y la clave llegan por variables de entorno con su `.example`; **no se tocan
  archivos de despliegue** (`infra/`, compose, nginx): si hace falta una línea ahí, se anota en el informe.
- **Tarea 2 (IA):** la consulta `precios` como está escrita abajo, leyendo el panorama de la misma URL base que el
  resto de las consultas del asistente (en el centro, la puerta del dueño). Si esa URL responde 404, la plantilla es
  la de servicio no disponible.
- `api/`, `movil/`, `front/` y `analitica/` no se tocan.

## Decisiones del controlador

- **El árbol de conocimiento son reglas fijas en código, no el modelo de IA.** El modelo solo redacta
  (`ia/AGENTS.md`). Umbrales en la tabla `ajuste` de ms-precios (migración `V5`).
- **La «probabilidad» nunca se inventa:** es la tasa de acierto del árbol al repasar las listas pasadas. Con menos de
  5 listas repasables no hay porcentaje: se dice «Aún sin historial suficiente». El rango esperado (S/) sale de los
  cambios reales de las listas pasadas de la misma hoja y solo con 3 casos o más.
- **Lectura por la API, no directa:** la app tiene una sola URL base y la IA solo lee de la API. Sin
  `GRIFO_PRECIOS_URL`, o con ms-precios caído, el panorama responde `disponible=false` y nada se rompe.

## Global Constraints (Restricciones globales)

- Rama `movil/v2-rediseno-m4` desde `develop` (`cbd1432`). Sin push ni PR. Commits `V2: …` en minúsculas sin tildes
  con `Co-Authored-By: Claude Fable 5.2 <noreply@anthropic.com>`.
- Se toca `precios/`, `api/` (paquete `producto/` o uno nuevo `precios/`), `ia/`, `movil/`, `docs/` y los tipos
  generados del front si cambia el OpenAPI. No tocar despliegue (`infra/`, compose, nginx): eso va en otra rama.
- Dinero y porcentajes en `BigDecimal`/`Decimal`; la app y el modelo no calculan.
- Todo aditivo: sin ms-precios configurado el sistema se comporta como hoy.
- Las reglas de `ia/AGENTS.md`, `movil/AGENTS.md`, `precios/AGENTS.md` y `api/AGENTS.md`.
- Sin Ollama local: la IA se prueba con el modelo simulado de sus pruebas.

## Review Focus (Foco de revisión)

1. Poco historial (una sola lista, señales de horas) → sin porcentaje ni rango; nunca división por cero ni un «100 %»
   con un caso. Tarea 0.
2. Señales viejas o ausentes (fuente caída) → la condición queda «sin dato», el pronóstico «No se puede estimar» y
   sale la alerta de fuente; nunca se evalúa con un dato vencido como si fuera de hoy. Tarea 0.
3. ms-precios caído o lento → la API responde `disponible=false` en menos de 6 s, y con el último panorama bueno
   marcado con su hora si tiene menos de 10 min. Tarea 1.
4. Una cifra del panorama que el modelo redondea o cambia → la verificación descarta la redacción y sale la
   plantilla. Tarea 2.
5. Un OPERADOR o un token vencido → 403/401 en el panorama; el ADMIN sí lo ve. Tareas 1 y 2.

---

### Task 0 (Tarea 0): ms-precios — panorama, alertas y árbol de conocimiento

**Files:** Create `precios/.../pronostico/{ArbolDeConocimiento,Variaciones,Repaso,Panorama,ServicioDePanorama}.java`,
`web/PanoramaController.java`, `db/migration/V5__arbol_de_conocimiento.sql`; Test en `precios/src/test/.../pronostico/`;
Modify `docs/v2/backend.md` (4.17).

**Interfaces (Produces):** `GET /api/v1/interno/panorama` (clave de servicio) y `GET /api/v1/panorama` (DUENO) →
`Panorama(OffsetDateTime generadoEn, List<Senal> senales, Pronostico pronostico, List<Alerta> alertas)`:
- `Senal(tipo, valor, unidad, fechaDato, variacionPct, dias, vigente)` para BRENT (3 días), WTI (3 días) y TC_VENTA
  (7 días). `variacionPct` = (último − valor más cercano a hace N días, con tolerancia de 1 día) / ese valor × 100, 1
  decimal `HALF_UP`; `null` si no hay dato en la ventana. `vigente=false` si el último dato tiene más de 48 h.
- `Pronostico(resultado, titulo, condiciones[Condicion(texto, valorHoy, cumple)], aciertos, repasadas,
  aciertoPct, rangoMin, rangoMax, productoDelRango)`; `resultado` ∈ `SUBIDA_PROBABLE`, `SUBIDA_POSIBLE`,
  `BAJADA_PROBABLE`, `BAJADA_POSIBLE`, `SIN_CAMBIO`, `NO_ESTIMABLE`; `cumple` es `true`/`false`/`null` (sin dato).
- Árbol (umbrales en `ajuste`: `arbol.brent_3d_pct`=4, `arbol.tc_7d_pct`=1, `arbol.margen_dias`=1,
  `arbol.cambio_minimo_pct`=0.5): Brent 3 d > umbral → si días desde la última lista ≥ intervalo medio − margen:
  `SUBIDA_PROBABLE`, si no `SUBIDA_POSIBLE`; Brent 3 d < −umbral → igual con `BAJADA_*`; si no, dólar 7 d > umbral →
  `SUBIDA_POSIBLE`; dólar 7 d < −umbral → `BAJADA_POSIBLE`; si no `SIN_CAMBIO`. Sin Brent vigente → `NO_ESTIMABLE`.
- Repaso: por cada lista `LEIDA` con lista anterior, evaluar el árbol con las señales de la víspera y comparar con el
  sentido real (promedio del cambio % de los valores comunes de ambas listas: > +mínimo sube, < −mínimo baja, si no
  estable; `*_PROBABLE` y `*_POSIBLE` cuentan como su sentido). `aciertoPct` solo con `repasadas >= 5`.
- `Alerta(tipo, gravedad, titulo, detalle, sede, producto, desde)`: `CALCULO_RETENIDO` y `LISTA_ILEGIBLE` (lo de
  `/intervencion`, ALTA), `EMERGENCIA_VIGENTE` (MEDIA), `SENAL_BRUSCA` (|Brent 3 d| o |dólar 7 d| sobre su umbral,
  MEDIA), `FUENTE_VENCIDA` (señal no vigente, o sin revisar Petroperú hace más de 24 h, ALTA), `SALTO_DE_PRECIO`
  (precio publicado en los últimos 7 días que cambió más de `arbol.salto_pct`=5 frente al anterior, MEDIA). Ordenadas
  por gravedad y fecha.

- [ ] Prueba que falla: cada rama del árbol; los puntos 1 y 2 del Review Focus; el repaso con 0, 4 y 6 listas; cada
  tipo de alerta; permisos (`/interno/` sin clave 401, `/panorama` con OPERADOR 403).
- [ ] Commit `V2: panorama de precios con alertas y arbol de conocimiento en ms-precios`.

### Task 1 (Tarea 1): API — retransmitir el panorama

**Files:** Modify `api/.../producto/ClientePrecios.java`; Create `api/.../producto/PanoramaDePreciosController.java`
(+ DTOs); Modify `SeguridadConfig`, `docs/v2/backend.md`; regenerar tipos del front; Test.

**Interfaces (Produces):** `GET /api/v1/precios/panorama` (DUENO, ADMIN) →
`PanoramaDePrecios(boolean disponible, OffsetDateTime consultadoEn, boolean desactualizado, …los campos de
Panorama)`. Caché de 60 s; si ms-precios falla, el último bueno de menos de 10 min con `desactualizado=true`; si no
hay, `disponible=false` con listas vacías. Sin `GRIFO_PRECIOS_URL`: `disponible=false` sin llamar a nadie.

- [ ] Prueba que falla: puntos 3 y 5 del Review Focus; campos desconocidos de ms-precios se ignoran;
  `PermisosPorRolTest` y `EsquemasUnicosTest` en verde.
- [ ] Commit `V2: panorama de precios de solo lectura en la api`.

### Task 2 (Tarea 2): IA — consulta `precios`

**Files:** Modify `ia/asistente/{herramientas.py,app.py,prompts/elegir.md,prompts/elegir_admin.md}`, `ia/README.md`,
`docs/v2/backend.md` (4.12); Test `ia/pruebas/test_precios.py`.

**Interfaces:** herramienta `precios(cliente, per)` (dueño y administrador): lee `/api/v1/precios/panorama` y los
precios por estación; hechos = señales, pronóstico (con sus condiciones y aciertos), alertas y precios vigentes;
plantilla en español que dice el pronóstico, por qué (condiciones) y las alertas; con `disponible=false`, plantilla
«El servicio de precios no está disponible ahora» (`solo_plantilla`). La respuesta de `/preguntar` no cambia de forma.

- [ ] Prueba que falla: «¿va a subir el precio?», «¿por qué se retuvo Premium?», «¿hay alertas de precios?» eligen
  `precios`; punto 4 del Review Focus; sin historial la plantilla no trae porcentaje; servicio no disponible.
- [ ] Commit `V2: el asistente responde sobre alertas y pronostico de precios`.

### Task 3 (Tarea 3): app — Asistente con alertas y pronóstico

**Files:** Create `datos/remoto/PanoramaApi.kt`, `dto/PanoramaDto.kt`, `datos/PanoramaRepository.kt`; Modify
`ui/asistente/*`, `ui/inicio/*` (contador de la campana), `di/Contenedor.kt`, `movil/AGENTS.md`, `docs/v2/movil.md`;
Tests de ViewModel y repositorio.

- [ ] Tarjeta «Próxima lista» (prototipo): título del resultado, «Acertó a de n» y porcentaje solo si vienen, las
  condiciones del árbol con su valor de hoy y «se cumple / no se cumple / sin dato», el rango si viene, y la nota
  «No cambia ningún precio: solo te avisa».
- [ ] Lista de alertas con gravedad por color y texto, hora, y «Revisar en Emergencia» en las de intervención.
- [ ] Sugerencias de pregunta («¿Sube la próxima lista?», «¿Hay alertas de precios?», «Precios de la semana») que
  envían la pregunta al asistente; el chat existente no cambia.
- [ ] `disponible=false` → sin tarjetas y una línea «Alertas de precios no disponibles»; `desactualizado` → hora del
  dato. Se refresca al entrar y cada 60 s mientras se ve; nunca cancela una carga en curso.
- [ ] Inicio: la campana suma las alertas de gravedad ALTA del panorama (si falla, queda como hoy).
- [ ] Prueba que falla: los estados anteriores; plurales; el porcentaje no se dibuja sin historial.
- [ ] Commit `V2: alertas de precios y pronostico en el asistente de la app`.

## Cobertura

| Pedido | Tarea |
|---|---|
| Avisar de cambios anómalos de precio | 0 (alertas), 1, 2, 3 |
| Árbol de conocimiento para predecir cambios | 0 (reglas y repaso), 2, 3 |
| El chat incluye reportes de ms-precios | 1, 2 |
| «Precio y volumen» de Estadísticas | No entra: se propone como parte aparte |
| Notificaciones push con la app cerrada | No entra: hoy se ven al abrir la app |

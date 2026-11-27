# Asistente predictivo, plan B: historial simulado y predicción de quiebre de stock — Implementation Plan

**Fecha:** 27/11/26

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Objetivo:** que el asistente responda cuándo llegará cada tanque a su nivel mínimo, con un pronóstico de consumo
hecho por árboles de decisión y su error medido.

**Arquitectura:** la analítica (Django, solo lectura) agrega el consumo diario por tanque desde una vista nueva y lo
pronostica con scikit-learn, comparando siempre contra un promedio simple y diciendo cuál acierta más. El asistente
(FastAPI) junta ese pronóstico con el stock y los niveles que calcula la API (Spring) y arma la fecha de quiebre en
código; el modelo de lenguaje solo redacta. Un generador crea seis meses de historia coherente en una sede vacía.

**Stack:** Django + DRF, scikit-learn 1.9.1, PostgreSQL 17, FastAPI, Python 3.14.

**Spec:** `docs/superpowers/specs/2026-11-27-asistente-predictivo-design.md` (etapas 3, 4 y 5).

## Global Constraints (Restricciones globales)

- `analitica/` solo lee, y solo el esquema `analitica`; una columna nueva llega por una migración nueva en
  `datos/migraciones` (la siguiente es `V32`). Nunca se edita una migración aplicada.
- El stock y los niveles los calcula Spring (`GET /api/v1/tanques/stock`); la analítica no los recalcula.
- En las respuestas, cantidades como `Decimal` a 3 decimales; nunca `float`.
- El modelo de lenguaje no calcula: la fecha de quiebre y los días se calculan en código y se verifican.
- Todo pronóstico se entrega con su error medido sobre días que el modelo no vio, y con el del promedio simple.
- El historial simulado se declara como simulado y no se aplica a una sede con ventas.
- Pruebas de `analitica/`: `.venv/bin/python manage.py test --settings=analitica.settings_pruebas` (base temporal).
  Pruebas de `ia/`: `.venv/bin/python -m unittest discover -s pruebas -t .`.
- Commits `V2: …`; documentación en `docs/v2/backend.md` en el mismo commit.

## Review Focus (Foco de revisión)

1. Un tanque con muy poca historia o sin despachos: responde «sin datos suficientes», no un número. (Tareas 1 y 2)
2. Días sin ventas dentro de la historia: cuentan como consumo cero, no se saltan. (Tarea 1)
3. El día de hoy (parcial) no entra en la historia ni en el error. (Tarea 1)
4. Un tanque que ya está bajo el mínimo, o cuyo consumo pronosticado es cero. (Tarea 2)
5. La analítica caída o sin configurar: el asistente lo dice con plantilla y las demás consultas siguen. (Tarea 2)

---

### Task 1 (Tarea 1): Pronóstico de consumo en la analítica

**Files:**
- Create: `datos/migraciones/V32__despachos_por_tanque_para_analitica.sql`, `analitica/pronostico/__init__.py`,
  `analitica/pronostico/consumo.py`, `analitica/pronostico/modelo.py`, `analitica/pronostico/views.py`,
  `analitica/pronostico/urls.py`, `analitica/pronostico/tests.py`
- Modify: `analitica/analitica/urls.py`, `analitica/analitica/settings.py` (app), `analitica/requirements.txt`,
  `analitica/AGENTS.md`, `docs/v2/backend.md` (4.16)

**Interfaces:**
- Produces (SQL): vista `analitica.despacho_de_tanque (id, tanque_id, fecha_hora, galones)` con `SELECT` para
  `grifo_analitica`. No toca `analitica.despacho` (viaja al centro tal como está).
- Produces: `consumo.diario(estacion_id: int | None, hasta: date) -> dict[int, list[tuple[date, Decimal]]]` — por
  tanque activo, un valor por día desde su primer despacho hasta `hasta` inclusive, con ceros, en hora de Lima.
- Produces: `modelo.pronosticar(serie: list[tuple[date, Decimal]], dias: int) -> Pronostico` con
  `Pronostico(metodo: str | None, valores: list[tuple[date, Decimal]], error: Error | None)` y
  `Error(dias: int, arbol: Decimal, promedio: Decimal, porcentual: Decimal | None)`.
  `metodo` es `"arbol"`, `"promedio"` o `None` (menos de 14 días de historia).
- Produces: `GET /analitica/v1/pronostico/consumo?estacionId=&dias=` (1 a 30, por defecto 14) →
  `[{tanqueId, estacionId, tanque, unidad, diasDeHistoria, metodo, promedioDiario, consumo: [{fecha, cantidad}],
  error: {diasEvaluados, errorMedio, errorMedioDelPromedio, errorPorcentual} | null}]`.

Reglas del modelo: menos de 14 días → sin pronóstico. De 14 a 55 → promedio de los mismos días de la semana (últimas
4 semanas), sin error medido. Desde 56 → se apartan los últimos 28 días, se entrena un bosque de árboles
(`RandomForestRegressor(n_estimators=200, min_samples_leaf=2, random_state=0)`) con día de la semana, día del mes,
quincena, fin de semana, tendencia, promedio de los mismos días de la semana de las 4 semanas previas y promedio de
los 7 días previos; se pronostican esos 28 días paso a paso y se mide el error absoluto medio del árbol y el del
promedio. Se usa el método con menor error, reentrenado con toda la historia. Un pronóstico nunca es negativo.

- [ ] **Step 1 (Paso 1): Pruebas que fallan** en `analitica/pronostico/tests.py`:
  - `test_los_dias_sin_ventas_cuentan_como_cero` y `test_el_dia_de_hoy_no_entra` sobre `consumo.diario`.
  - `test_con_menos_de_14_dias_no_hay_pronostico`: `metodo is None`, `valores == []`.
  - `test_con_un_mes_usa_el_promedio_por_dia_de_la_semana`: 30 días con 100 de lunes a viernes y 200 sábado y domingo
    → `metodo == "promedio"`, el sábado pronosticado es `200.000` y el martes `100.000`, `error is None`.
  - `test_con_seis_meses_mide_el_error_y_elige_el_mejor`: 180 días con patrón semanal, quincena y ruido fijo →
    `error.dias == 28`, `metodo` es el de menor error, `error.porcentual < 15`, y el sábado pronosticado supera al
    martes.
  - `test_un_pronostico_nunca_es_negativo`: serie que cae a cero.
  - Servicio: 200 con la forma de arriba; `dias=0`, `dias=31` y `dias=x` → 422; OPERADOR → 403; `estacionId` filtra;
    las cantidades salen con 3 decimales.
- [ ] **Step 2 (Paso 2): Verlas fallar.** Expected: `ModuleNotFoundError: No module named 'pronostico'`.
- [ ] **Step 3 (Paso 3): Implementar** migración, módulos, ruta y permiso (`PuedeLeerReportes`).
- [ ] **Step 4 (Paso 4): Documentar** en `backend.md` 4.16 y la excepción en `analitica/AGENTS.md` (pronosticar es
  estadística sobre sumas, no una regla del negocio; el stock sigue siendo de Spring).
- [ ] **Step 5 (Paso 5): Verlas pasar**, batería de la analítica y `manage.py check`.
- [ ] **Step 6 (Paso 6): Commit** `V2: pronostico de consumo por tanque en la analitica`.

### Task 2 (Tarea 2): La consulta `quiebre_de_stock` del asistente

**Files:**
- Modify: `ia/asistente/config.py`, `ia/asistente/herramientas.py`, `ia/asistente/modelo.py`, `ia/asistente/app.py`,
  `ia/asistente/prompts/elegir.md`, `ia/asistente/prompts/redactar.md`, `ia/evaluacion/banco.json`, `ia/.env.example`,
  `docs/v2/backend.md` (4.12)
- Test: `ia/pruebas/test_quiebre_de_stock.py`

**Interfaces:**
- Consumes: `GET /analitica/v1/pronostico/consumo?dias=30` (Tarea 1) y `GET /api/v1/tanques` + `/tanques/stock`.
- Produces: `config.ANALITICA_URL` (`IA_ANALITICA_URL`, vacío por defecto).
- Produces: `herramientas.quiebre_de_stock(cliente, per) -> Resultado`, en `HERRAMIENTAS` (dueño y administrador).

Cálculo, en código y con `Decimal`: se resta al stock el consumo pronosticado día a día; el primer día en que el stock
queda en o bajo el nivel mínimo es la fecha de quiebre («en N días, el DD/MM»). Si en 30 días no lo cruza: «más de 30
días». Ya bajo el mínimo: «ya está bajo el mínimo». Sin pronóstico: «sin datos suficientes». La respuesta ordena por
urgencia y dice el método y su error.

- [ ] **Step 1 (Paso 1): Pruebas que fallan:** fecha de quiebre exacta con consumo conocido; tanque ya bajo el
  mínimo; tanque sin pronóstico; más de 30 días; orden por urgencia; analítica sin configurar o caída → plantilla
  «El pronóstico no está disponible ahora.» (`solo_plantilla`); la plantilla solo trae cifras de los hechos; por
  palabras: «¿cuándo se acaba el Regular?», «¿cuándo debo pedir combustible?» → `quiebre_de_stock`, y «¿cuánto queda
  en los tanques?» sigue en `tanques`; el banco tiene al menos 5 casos.
- [ ] **Step 2 (Paso 2): Verlas fallar.**
- [ ] **Step 3 (Paso 3): Implementar.**
- [ ] **Step 4 (Paso 4): Documentar** en `backend.md` 4.12 y `.env.example`.
- [ ] **Step 5 (Paso 5): Verlas pasar** y la batería completa.
- [ ] **Step 6 (Paso 6): Commit** `V2: el asistente pronostica cuando se acaba cada tanque`.

### Task 3 (Tarea 3): Historial simulado de seis meses

**Files:**
- Create: `datos/semillas/historial_simulado.py`, `datos/semillas/pruebas/test_historial_simulado.py`
- Modify: `datos/semillas/README.md`

**Interfaces:**
- Produces: `historial_simulado.generar(equipo: Equipo, dias: int, hasta: date, semilla: int) -> Iterator[str]` (SQL)
  y el script `python3 datos/semillas/historial_simulado.py --dias 180 --salida historial.sql`, que lee el equipo de
  la base (mangueras, tanques, operadores, series) por `psql` y se niega si la sede ya tiene ventas.

La historia es completa y en orden: precios por tramo, una caja por operador y turno, ventas con su despacho, detalle,
pago y comprobante `ACEPTADO` con correlativo continuo, recepciones de cisterna cuando un tanque baja de su mínimo y una
medición diaria por tanque. Patrón: más ventas de 6 a 9 y de 17 a 20, viernes y sábado, y en quincena.

- [ ] **Step 1 (Paso 1): Pruebas que fallan** (lógica pura, sin base): misma semilla → mismo SQL; cada venta cuadra
  (gravada + IGV = total; pagos = total; importe = cantidad × precio a 2 decimales); correlativos sin huecos ni
  repetidos por serie; ningún tanque queda negativo ni sobre su capacidad; el sábado vende más que el martes.
- [ ] **Step 2 (Paso 2): Verlas fallar.**
- [ ] **Step 3 (Paso 3): Implementar.**
- [ ] **Step 4 (Paso 4): Prueba con base real:** base temporal con todas las migraciones, equipo mínimo, aplicar el
  SQL y comprobar con consultas: sin `uuid` ni comprobantes repetidos, series sin huecos, pagos y detalle suman el
  total, ninguna venta con precio fuera de su tramo, stock teórico dentro de la capacidad.
- [ ] **Step 5 (Paso 5): Documentar** en `datos/semillas/README.md`.
- [ ] **Step 6 (Paso 6): Commit** `V2: historial simulado de seis meses para una sede`.

### Task 4 (Tarea 4): Prueba de punta a punta en local

- [ ] **Step 1 (Paso 1):** base temporal con migraciones + API local en modo celda + equipo + historial; analítica y
  asistente locales apuntando a ellas.
- [ ] **Step 2 (Paso 2):** preguntar «¿cuándo se acaba cada tanque?» y guardar la respuesta y el error del pronóstico
  en `ia/evaluacion/resultados/`.
- [ ] **Step 3 (Paso 3):** volver a medir el banco con el modelo local. Commit `V2: prueba local de la prediccion`.

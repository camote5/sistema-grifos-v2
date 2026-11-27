# Asistente predictivo, plan A: evaluación, proveedor de modelo y árbol de conocimiento — Implementation Plan

**Fecha:** 27/11/26

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Objetivo:** medir el modelo actual con un banco de preguntas, permitir un modelo en la nube con respaldo local, y dar
al asistente un árbol de conocimiento del equipamiento que se consulta por partes.

**Arquitectura:** todo vive en `ia/`. Un módulo nuevo (`proveedores.py`) decide a qué modelo se le habla; `modelo.py`
deja de conocer a Ollama. Otro módulo (`conocimiento.py`) arma el árbol desde la API de la sede con el token de quien
pregunta y devuelve un nodo con su vecindad. La consulta `equipamiento` lo expone igual que las demás consultas.

**Stack:** Python 3.14, FastAPI, httpx, unittest (sin dependencias nuevas).

**Spec:** `docs/superpowers/specs/2026-11-27-asistente-predictivo-design.md` (etapas 0, 1 y 2).

## Global Constraints (Restricciones globales)

- El modelo nunca calcula ni recuerda cifras; toda redacción pasa por `verificacion.no_respaldados` (`ia/AGENTS.md`).
- El asistente usa el token de quien pregunta; no tiene credenciales propias de la API.
- `IA_NUBE_CLAVE` solo llega por variable de entorno: nunca en el repositorio, en un log ni en una respuesta.
- Sin `IA_NUBE_URL`, `IA_NUBE_CLAVE` e `IA_NUBE_MODELO` los tres definidos, el comportamiento es el de hoy.
- Las pruebas no usan red: API y modelos simulados con `httpx.MockTransport`. Comando: desde `ia/`,
  `.venv/bin/python -m unittest discover -s pruebas -t .` (hoy: 106 pruebas, OK).
- Dinero y volúmenes como `Decimal`. Identificadores en español sin tildes ni ñ.
- Una consulta nueva = función en `herramientas.py` con plantilla, entrada en `prompts/elegir.md` y prueba.
- Commits `V2: <qué hace>` en minúsculas, hasta 72 caracteres, sin punto final. Documentar en
  `docs/v2/backend.md` 4.12 en el mismo commit que cambia el comportamiento.

## Review Focus (Foco de revisión)

1. La nube responde 200 con un cuerpo que no es el esperado (sin `choices`, contenido vacío o JSON roto): debe caer a
   Ollama, no romper la petición. (Tarea 2)
2. La clave de la nube aparece en un log o en un mensaje de error que llega al usuario. (Tarea 2)
3. Un código con otra forma de escribirlo («m 8 6», «manguera 8 de la isla 6», minúsculas, «isla 2»): debe encontrar
   el nodo o decir que no lo encuentra, nunca devolver otro. (Tarea 4)
4. Una sede sin tanques o una isla sin surtidores: el árbol se arma y responde sin fallar. (Tarea 4)
5. En el centro sin sede nombrada, `equipamiento` pide elegir la sede como las demás consultas. (Tarea 5)

---

### Task 1 (Tarea 1): Banco de evaluación y su puntaje

**Files:**
- Create: `ia/evaluacion/__init__.py`, `ia/evaluacion/puntaje.py`, `ia/evaluacion/banco.json`, `ia/evaluacion/evaluar.py`
- Test: `ia/pruebas/test_evaluacion.py`

**Interfaces:**
- Produces: `puntaje.calificar(casos: list[dict], elegir: Callable[[str, str], dict]) -> dict` con claves
  `total`, `herramienta_ok`, `periodo_ok`, `por_palabras`, `fallos` (lista de `{pregunta, esperada, obtenida}`),
  `por_herramienta` (`{nombre: {"total": n, "ok": n}}`) y `segundos` (lista de tiempos por caso).
- Produces: `puntaje.cargar_banco(ruta: Path) -> list[dict]`, que valida cada caso.

- [ ] **Step 1 (Paso 1): Escribir las pruebas que fallan** en `ia/pruebas/test_evaluacion.py`:
  - `test_cuenta_aciertos_de_herramienta_y_de_periodo`: dos casos, un `elegir` falso que acierta uno y en el otro acierta
    la herramienta pero no el periodo → `total == 2`, `herramienta_ok == 2`, `periodo_ok == 1`.
  - `test_registra_el_fallo_con_lo_esperado_y_lo_obtenido`: el falso devuelve `tanques` para un caso de `ventas` →
    `fallos == [{"pregunta": …, "esperada": "ventas", "obtenida": "tanques"}]`.
  - `test_cuenta_las_elegidas_por_palabras`: el falso devuelve `"por": "palabras"` → `por_palabras == 1`.
  - `test_el_banco_del_repositorio_es_valido`: `cargar_banco` sobre `banco.json` devuelve al menos 50 casos; cada
    `herramienta` existe para su `rol` según `herramientas_de(rol)` o es `fuera_de_alcance`; cada `periodo` está en
    `PERIODOS`; toda consulta de `herramientas_de("ADMIN")` y `fuera_de_alcance` aparece al menos 3 veces.
  - `test_un_caso_sin_pregunta_no_se_acepta`: `cargar_banco` lanza `ValueError` nombrando el número del caso.
- [ ] **Step 2 (Paso 2): Verlas fallar.** Expected: `ModuleNotFoundError: No module named 'evaluacion'`.
- [ ] **Step 3 (Paso 3): Implementar `puntaje.py`** con las dos funciones. `calificar` mide el tiempo de cada llamada
  con `time.perf_counter`. Un caso acierta el periodo solo si también acertó la herramienta; en `fuera_de_alcance` el
  periodo no se evalúa (cuenta como acierto).
- [ ] **Step 4 (Paso 4): Escribir `banco.json`** con al menos 50 casos reales del dueño y del administrador: todas las
  consultas de cada rol, fuera de alcance (clima, chistes, pedir que calcule un descuento), errores de tipeo
  («cuanto bendi oy»), sinónimos y periodos variados.
- [ ] **Step 5 (Paso 5): Implementar `evaluar.py`** como script: `python -m evaluacion.evaluar [--redactar] [--salida
  <archivo.md>]`. Corre `calificar` con `modelo.elegir`, imprime una tabla en Markdown (acierto de herramienta, de
  periodo, por palabras, mediana y máximo de tiempo, lista de fallos) y con `--salida` la guarda. Con `--redactar`,
  para los casos de `ventas` y `tanques` redacta con hechos fijos de ejemplo y cuenta las redacciones descartadas por
  `no_respaldados`.
- [ ] **Step 6 (Paso 6): Verlas pasar** y correr la batería completa. Expected: `OK`, 111 pruebas.
- [ ] **Step 7 (Paso 7): Commit** `V2: banco de evaluacion del asistente`.

### Task 2 (Tarea 2): Proveedor de modelo con respaldo local

**Files:**
- Create: `ia/asistente/proveedores.py`
- Modify: `ia/asistente/config.py`, `ia/asistente/modelo.py` (`_chat`), `ia/.env.example`
- Test: `ia/pruebas/test_proveedores.py`

**Interfaces:**
- Produces: `proveedores.Respuesta(texto: str, modelo: str)` (dataclass congelada).
- Produces: `proveedores.conversar(sistema: str, usuario: str, formato: dict | None = None, *,
  transporte: httpx.BaseTransport | None = None) -> Respuesta`; lanza `proveedores.ModeloNoDisponible`.
- Produces: `proveedores.descripcion() -> dict` → `{"principal": <modelo>, "respaldo": <modelo o None>}`.
- Produces: `config.NUBE_URL`, `config.NUBE_CLAVE`, `config.NUBE_MODELO`, `config.NUBE_TIEMPO` (float, por defecto 20) y
  `config.nube_activa() -> bool` (los tres primeros no vacíos).
- Consumes: `modelo.ModeloNoDisponible` pasa a ser un alias de `proveedores.ModeloNoDisponible`.

- [ ] **Step 1 (Paso 1): Escribir las pruebas que fallan** (transporte simulado que distingue por host; `config`
  parchado con `patch.object`):
  - `test_sin_nube_configurada_responde_ollama`: → `Respuesta("hola", "qwen3.5:9b")`; ninguna petición a la nube.
  - `test_con_nube_configurada_responde_la_nube`: petición a `<NUBE_URL>/chat/completions` con cabecera
    `Authorization: Bearer <clave>`, cuerpo con `model`, `temperature: 0` y los dos mensajes → `modelo == NUBE_MODELO`.
  - `test_la_eleccion_pide_json_con_su_esquema`: con `formato`, el cuerpo a la nube lleva
    `response_format == {"type": "json_schema", "json_schema": {"name": "eleccion", "schema": formato}}`.
  - `test_la_nube_caida_cae_a_ollama`: parametrizada con `subTest` sobre error de conexión, tiempo agotado, 429, 500,
    401, 200 sin `choices`, 200 con contenido vacío y 200 con cuerpo que no es JSON → responde Ollama.
  - `test_si_fallan_los_dos_no_hay_modelo`: → `ModeloNoDisponible`.
  - `test_la_clave_no_aparece_en_el_error_ni_en_el_registro`: con `assertLogs`, la nube devuelve 401; ni el mensaje
    registrado ni `str()` de la excepción contienen la clave.
- [ ] **Step 2 (Paso 2): Verlas fallar.** Expected: `ModuleNotFoundError: No module named 'asistente.proveedores'`.
- [ ] **Step 3 (Paso 3): Implementar** `config` (variables `IA_NUBE_URL`, `IA_NUBE_CLAVE`, `IA_NUBE_MODELO`,
  `IA_NUBE_TIEMPO`) y `proveedores.py`. La petición a Ollama es la de hoy (`/api/chat`, `think: False`,
  `keep_alive: "30m"`, `temperature: 0`, `num_ctx: 8192`, `format`). El registro de un fallo de la nube dice el motivo
  (estado HTTP o tipo de error), nunca la clave ni el texto de la pregunta.
- [ ] **Step 4 (Paso 4): `modelo._chat` delega** en `proveedores.conversar` y devuelve `Respuesta`; `elegir` usa
  `.texto`; `redactar` devuelve la `Respuesta` entera (la Tarea 3 usa `.modelo`). Ajustar las pruebas existentes que
  parchan `modelo.redactar` con un texto: ahora devuelven `Respuesta(texto, "prueba")`.
- [ ] **Step 5 (Paso 5): `.env.example`** con las cuatro variables comentadas y el aviso de que con la nube la pregunta
  y sus datos salen a un tercero.
- [ ] **Step 6 (Paso 6): Verlas pasar** y la batería completa. Expected: `OK`.
- [ ] **Step 7 (Paso 7): Commit** `V2: el asistente admite un modelo en la nube con respaldo local`.

### Task 3 (Tarea 3): La respuesta dice qué modelo redactó

**Files:**
- Modify: `ia/asistente/app.py`, `docs/v2/backend.md` (4.12), `despliegue/README.md` (variables del asistente)
- Test: `ia/pruebas/test_asistente.py`

**Interfaces:**
- Consumes: `modelo.redactar(...) -> proveedores.Respuesta`, `proveedores.descripcion()`.
- Produces: en `POST /preguntar`, el campo `modelo` (texto o `null`); en `GET /salud`,
  `{"estado": "OK", "modelo": <principal>, "respaldo": <respaldo o null>}`.

- [ ] **Step 1 (Paso 1): Pruebas que fallan:**
  - `test_la_respuesta_dice_que_modelo_la_redacto`: redacción válida de `Respuesta(…, "gpt-prueba")` →
    `r["modelo"] == "gpt-prueba"` y `r["origen"] == "modelo"`.
  - `test_una_plantilla_no_nombra_modelo`: cifra inventada → `r["modelo"] is None`.
  - `test_salud_informa_principal_y_respaldo`.
- [ ] **Step 2 (Paso 2): Verlas fallar.** Expected: `KeyError: 'modelo'`.
- [ ] **Step 3 (Paso 3): Implementar** en `app.py` (todas las salidas de `preguntar` llevan `modelo`).
- [ ] **Step 4 (Paso 4): Documentar** en `backend.md` 4.12 el proveedor configurable, el orden de respaldo, el campo
  `modelo` y que con la nube los datos salen a un tercero.
- [ ] **Step 5 (Paso 5): Verlas pasar** y la batería completa.
- [ ] **Step 6 (Paso 6): Commit** `V2: la respuesta del asistente dice que modelo la redacto`.

### Task 4 (Tarea 4): El árbol de conocimiento

**Files:**
- Create: `ia/asistente/conocimiento.py`
- Test: `ia/pruebas/test_conocimiento.py`

**Interfaces:**
- Produces: `conocimiento.Nodo(tipo: str, codigo: str, datos: dict, padre: "Nodo | None", hijos: list["Nodo"])`
  con `tipo` en `estacion`, `isla`, `surtidor`, `manguera`, `ramal`, `tanque`.
- Produces: `conocimiento.armar(cliente: ClienteGrifo) -> Nodo` (la raíz es la estación).
- Produces: `conocimiento.buscar(raiz: Nodo, elemento: str | None) -> Nodo | None` (`None` o vacío → la raíz).
- Produces: `conocimiento.vecindad(nodo: Nodo) -> dict` → `{"elemento", "tipo", "datos", "camino": [...],
  "contiene": [...], "reglas": [...]}`.
- Produces: `conocimiento.REGLAS: dict[str, list[str]]` por tipo de nodo.

El árbol tiene dos ramas bajo la estación: islas → surtidores → mangueras, y tanques → ramales. La manguera guarda en
`datos` su `ramal`, `tanque` y `combustible`; el ramal guarda la `manguera` que alimenta o «libre». El «camino» de una
manguera es isla → surtidor → manguera → ramal → tanque → combustible.

- [ ] **Step 1 (Paso 1): Pruebas que fallan** (API simulada con una estación E01: isla `I-01` con `S1-I1` (mangueras
  `M-1-1` Regular por `R-R-1`, `M-2-1` Premium por `P-R-1`) y `S2-I1` (`M-7-1` Regular por `R-R-2`); isla `I-02` sin
  mangueras; tanques `T-REG` (ramales `R-R-1`, `R-R-2`, `R-R-3` libre) y `T-PRE` (`P-R-1`), con su stock):
  - `test_arma_las_dos_ramas`: la raíz tiene 2 islas y 2 tanques; `S1-I1` tiene 2 mangueras; `T-REG` tiene 3 ramales.
  - `test_busca_por_codigo_sin_importar_mayusculas_ni_espacios`: `"m-7-1"`, `" M-7-1 "` y `"M 7 1"` → la misma manguera.
  - `test_busca_por_descripcion`: `"manguera 7 de la isla 1"` → `M-7-1`; `"isla 2"` → `I-02`; `"surtidor 2 de la isla
    1"` → `S2-I1`.
  - `test_un_codigo_que_no_existe_no_devuelve_otro`: `"M-9-9"` y `"isla 7"` → `None`.
  - `test_la_vecindad_de_una_manguera_trae_su_camino_completo`: `camino` de `M-7-1` ==
    `["Isla I-01", "Surtidor S2-I1", "Manguera M-7-1", "Ramal R-R-2", "Tanque T-REG", "Gasohol Regular"]`.
  - `test_la_vecindad_de_un_tanque_lista_sus_ramales_y_su_stock`: `contiene` nombra los 3 ramales, con «libre» en
    `R-R-3`; `datos` trae stock, capacidad, porcentaje y nivel ya formateados con `formato`.
  - `test_las_reglas_son_las_de_su_tipo`: la vecindad de `S2-I1` incluye «Sus mangueras toman los números 7 a 12 de la
    isla» y «Admite hasta 6 mangueras».
  - `test_una_sede_sin_tanques_ni_surtidores_no_falla`: API con una isla vacía → raíz con 1 isla y 0 tanques.
- [ ] **Step 2 (Paso 2): Verlas fallar.** Expected: `ModuleNotFoundError: No module named 'asistente.conocimiento'`.
- [ ] **Step 3 (Paso 3): Implementar.** `armar` lee `GET /api/v1/islas`, `/api/v1/tanques`, `/api/v1/tanques/stock` y
  `/api/v1/ramales`. `buscar` normaliza (mayúsculas, espacios y guiones) y prueba, en orden: código exacto de
  cualquier nodo; patrones de descripción (`manguera N de la isla M`, `surtidor N de la isla M`, `isla N`). El bloque
  de números de un surtidor se calcula como `6·(n−1)+1` a `6·n`. Reglas fijas por tipo, copiadas de
  `docs/v2/backend.md` 4.1 y 4.13.
- [ ] **Step 4 (Paso 4): Verlas pasar** y la batería completa.
- [ ] **Step 5 (Paso 5): Commit** `V2: arbol de conocimiento del equipamiento de la sede`.

### Task 5 (Tarea 5): La consulta `equipamiento`

**Files:**
- Modify: `ia/asistente/herramientas.py`, `ia/asistente/modelo.py`, `ia/asistente/app.py`,
  `ia/asistente/prompts/elegir.md`, `ia/evaluacion/banco.json`, `docs/v2/backend.md` (4.12)
- Test: `ia/pruebas/test_equipamiento.py`, `ia/pruebas/test_evaluacion.py`

**Interfaces:**
- Consumes: `conocimiento.armar`, `buscar`, `vecindad`.
- Produces: `herramientas.equipamiento(cliente: ClienteGrifo, per: Periodo, elemento: str | None = None) -> Resultado`
  y `herramientas.HERRAMIENTAS_ELEMENTO = {"equipamiento": equipamiento}` (dueño y administrador).
- Produces: el esquema de elección gana `elemento` (`string | null`, obligatorio).

- [ ] **Step 1 (Paso 1): Pruebas que fallan:**
  - `test_responde_de_que_tanque_sale_una_manguera`: `elemento="M-7-1"` → la plantilla contiene «M-7-1», «R-R-2»,
    «T-REG» y «Gasohol Regular».
  - `test_sin_elemento_resume_la_sede`: → la plantilla dice cuántas islas, surtidores, mangueras y tanques hay.
  - `test_un_elemento_que_no_existe_lo_dice`: `elemento="M-9-9"` → «No encuentro M-9-9 en esta sede»;
    `solo_plantilla is True`.
  - `test_el_servicio_elige_equipamiento_y_pasa_el_elemento` (servicio completo, `modelo.elegir` parchado con
    `{"herramienta": "equipamiento", …, "elemento": "S2-I1"}`): `r["herramienta"] == "equipamiento"` y la respuesta
    nombra `S2-I1`.
  - `test_por_palabras_un_codigo_de_manguera_elige_equipamiento`: `elegir_por_palabras("¿de qué tanque sale la
    M-8-6?")` → `herramienta == "equipamiento"`, `elemento == "M-8-6"`; igual con «¿qué mangueras tiene la isla 2?»
    (`elemento == "isla 2"`); «¿cuánto queda en los tanques?» sigue siendo `tanques`.
  - `test_en_el_centro_sin_sede_pide_elegirla` (con `config.SEDES` y `CENTRO_URL` parchados).
  - En `test_evaluacion.py`: el banco tiene al menos 6 casos de `equipamiento`.
- [ ] **Step 2 (Paso 2): Verlas fallar.** Expected: `AttributeError: … has no attribute 'equipamiento'`.
- [ ] **Step 3 (Paso 3): Implementar.** `equipamiento` arma el árbol, busca y devuelve `Resultado("equipamiento",
  vecindad, plantilla)`. En `modelo.py`: `elemento` en el esquema (los dos roles) y en `elegir_por_palabras`
  (expresiones para `M-n-n`, `Sn-In`, `I-nn`, `<letra>-R-n`, «isla N», «surtidor N», «manguera N», «ramal»), evaluadas
  antes que `tanques`. En `app.py`: despacho con `eleccion.get("elemento")`. En `prompts/elegir.md`: la entrada
  `"equipamiento"` y la instrucción de `elemento`. Actualizar `FUERA_DE_ALCANCE` para mencionar el equipamiento.
- [ ] **Step 4 (Paso 4): Agregar al banco** los casos de `equipamiento` (con y sin código, con descripción en palabras).
- [ ] **Step 5 (Paso 5): Documentar** la consulta en `backend.md` 4.12.
- [ ] **Step 6 (Paso 6): Verlas pasar** y la batería completa.
- [ ] **Step 7 (Paso 7): Commit** `V2: el asistente ubica cualquier pieza del equipamiento`.

### Task 6 (Tarea 6): Medir el modelo actual

**Files:**
- Create: `ia/evaluacion/resultados/2026-11-27-qwen3.5-9b.md`
- Modify: `ia/README.md` (cómo evaluar un modelo)

- [ ] **Step 1 (Paso 1): Correr** desde `ia/`, con Ollama en marcha:
  `.venv/bin/python -m evaluacion.evaluar --redactar --salida evaluacion/resultados/2026-11-27-qwen3.5-9b.md`.
  Expected: el archivo existe y trae el total de casos del banco, los porcentajes y la lista de fallos.
- [ ] **Step 2 (Paso 2): Documentar** en `ia/README.md` el comando y cómo comparar con otro modelo (definir las
  variables `IA_NUBE_*` y volver a correr con otra `--salida`).
- [ ] **Step 3 (Paso 3): Commit** `V2: medicion del modelo local del asistente`.

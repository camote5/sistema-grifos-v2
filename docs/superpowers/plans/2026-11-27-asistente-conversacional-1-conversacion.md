# Asistente conversacional (entrega 1 de 3) — Implementation Plan

**Fecha:** 27/11/26

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Objetivo:** que el asistente salude por el nombre, converse, entienda preguntas de seguimiento y reconozca una sede por su nombre, sin inventar datos.

**Arquitectura:** una consulta nueva `conversacion` (módulo `ia/asistente/conversacion.py`) que nunca lleva cifras; `elegir` recibe un historial corto que el cliente reenvía y que solo se usa para elegir; `app.py` resuelve la sede por nombre con `GET /api/v1/sedes` del centro. Panel y app guardan y reenvían los últimos 4 turnos.

**Stack:** Python 3.14 + FastAPI + pytest (`ia/`), React + Vitest (`front/`), Kotlin (`movil/`).

**Spec:** `docs/superpowers/specs/2026-11-27-asistente-conversacional-y-quiebre-en-el-centro-design.md` (parte 1).

Las entregas 2 (el despacho completo al centro) y 3 (pronóstico de toda la empresa) tienen su propio plan.

## Global Constraints (Restricciones globales)

- Ninguna cifra llega al usuario sin salir de una consulta hecha en ese turno. La conversación no lleva cifras: ni dígitos ni números en palabras.
- El historial solo entra en `elegir`. `redactar` recibe la pregunta, el nombre y los datos del turno.
- El historial viene del cliente: se valida, se recorta a 4 turnos y lo que no esté en las listas se ignora.
- Sin `historial`, el mensaje que recibe el modelo al elegir es idéntico al de hoy (la medición de 68/70 no se mueve por esto).
- Sin modelo, todo responde con plantilla.

## Review Focus (Foco de revisión)

- Un «hola, ¿cuánto se vendió hoy?» es de ventas, no una conversación.
- Una redacción de saludo con una cifra («llevas 12 ventas hoy») se descarta.
- Un historial con una consulta que el rol no tiene (el dueño enviando `asistencia`) no le abre esa consulta.
- Dos sedes nombradas, o un nombre que es parte de otra palabra («sur» en «surtidor»), no eligen sede.
- `nombre` ausente, vacío o igual al usuario: saluda sin nombre.

---

### Task 1 (Tarea 1): la consulta «conversacion»

**Files:** Create `ia/asistente/conversacion.py`, `ia/asistente/prompts/conversar.md`, `ia/pruebas/test_conversacion.py`. Modify `ia/asistente/modelo.py`, `ia/asistente/app.py`, `ia/asistente/prompts/elegir.md`, `ia/asistente/prompts/redactar.md`.

**Interfaces — Produces:**
- `conversacion.primer_nombre(yo: dict) -> str | None`
- `conversacion.tipo_de(pregunta: str) -> str | None` → `saludo`, `gracias`, `despedida`, `ayuda` o `None`
- `conversacion.plantilla(tipo: str | None, nombre: str | None, rol: str, ahora: datetime) -> str`
- `conversacion.fuera_de_alcance(nombre: str | None, rol: str) -> str`
- `conversacion.sin_cifras(texto: str) -> bool`
- `modelo.conversar(pregunta: str, nombre: str | None, rol: str, ahora: datetime) -> proveedores.Respuesta`
- `modelo.redactar(pregunta, hechos, nombre: str | None = None)`
- La respuesta de `/preguntar` con `herramienta: "conversacion"`, `datos: None`.

- [ ] Pruebas que fallan: saludo con nombre de plantilla sin modelo; redacción del modelo aceptada si no trae cifras y descartada si trae un dígito o «doce»; «hola, ¿cuánto se vendió hoy?» por palabras es `ventas`; `fuera_de_alcance` nombra a la persona; `nombre` igual a `username` → sin nombre; en el centro sin sede, un saludo responde sin pedir sede.
- [ ] Verlas fallar, implementar, verlas pasar con toda la batería de `ia/`.
- [ ] Commit.

### Task 2 (Tarea 2): memoria para elegir

**Files:** Modify `ia/asistente/app.py`, `ia/asistente/modelo.py`, `ia/asistente/prompts/elegir.md`. Create `ia/pruebas/test_memoria.py`.

**Interfaces — Produces:**
- Petición: `historial: [{pregunta, herramienta, periodo, fecha, trabajador, elemento, comprobante, sede}]` (todo opcional salvo `pregunta`).
- Respuesta: `contexto: {herramienta, periodo, fecha, trabajador, elemento, comprobante, sede}`.
- `modelo.elegir(pregunta, rol="DUENO", historial: list[dict] | None = None)`; `modelo.elegir_por_palabras(pregunta, rol, historial=None)`.

- [ ] Pruebas que fallan: sin historial el mensaje al modelo es exactamente la pregunta; con historial lleva los turnos sin ninguna cifra ni texto de respuesta; por palabras, «¿y ayer?» tras `ventas/hoy` → `ventas/ayer`; un turno con consulta ajena al rol se ignora; más de 4 turnos → los últimos 4; `redactar` nunca recibe el historial.
- [ ] Verlas fallar, implementar, verlas pasar. Commit.

### Task 3 (Tarea 3): sedes por nombre

**Files:** Modify `ia/asistente/app.py`. Create `ia/asistente/sedes.py`, `ia/pruebas/test_sedes_por_nombre.py`.

**Interfaces — Produces:** `sedes.nombradas(pregunta: str, nombres: dict[str, str]) -> list[str]` (códigos, sin repetir); `sedes.nombres(cliente_del_centro) -> dict[str, str]` con caché de 5 minutos; la respuesta lleva `sede` y `sedeNombre` y el texto empieza con el nombre de la sede.

- [ ] Pruebas que fallan: «sede norte», «norte», «Sede Norté» y «E02» → E02; «surtidor» no nombra a «Sede Sur»; dos sedes → pide elegir y lista los nombres; el centro caído → solo códigos; un seguimiento sin sede usa la del turno anterior; «todas las sedes» la suelta.
- [ ] Verlas fallar, implementar, verlas pasar. Commit.

### Task 4 (Tarea 4): panel y app envían el historial

**Files:** Modify `front/compartido/api/asistente.ts` y su prueba, `front/panel/src/secciones/asistente/` y su prueba, `movil/.../AsistenteApi.kt`, `AsistenteRepository.kt`, `AsistenteViewModel.kt` y sus pruebas.

- [ ] Pruebas que fallan: la segunda pregunta envía el turno anterior con su contexto; «Nueva conversación» lo vacía; nunca más de 4.
- [ ] Implementar; baterías de `front/` completas; la app por su CI. Commit.

### Task 5 (Tarea 5): medición y documentos

**Files:** Modify `ia/evaluacion/banco.json`, `puntaje.py`, `evaluar.py`, `ia/pruebas/test_evaluacion.py`, `docs/v2/backend.md` (4.12), `ia/README.md`. Create `ia/evaluacion/resultados/2026-11-27-conversacion-qwen3.5-9b.md`.

- [ ] El banco suma saludos, charla y conversaciones de dos y tres turnos (campo `historial`); `calificar` lo pasa a `elegir`.
- [ ] Medir con el modelo local antes (banco viejo) y después (banco nuevo), con `--redactar`; guardar el informe.
- [ ] Documentar. Commit.

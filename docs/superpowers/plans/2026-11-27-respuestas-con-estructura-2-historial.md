# Historial del asistente en la VM — plan de implementación

**Fecha:** 27/11/26

**Objetivo:** que la conversación con el asistente quede guardada en la máquina y vuelva a aparecer al abrir el
asistente en el panel o en la app.

**Arquitectura:** el asistente guarda cada turno respondido en un archivo SQLite sobre un volumen (`IA_HISTORIAL`), por
persona, y lo sirve con `GET`/`DELETE /api/v1/asistente/historial`. El panel y la app lo cargan al abrir. El archivo es
un registro para volver a mostrar: no participa en elegir ni en redactar.

**Stack:** FastAPI + sqlite3 (asistente), Docker Compose y nginx (despliegue), React (panel), Kotlin (app).

**Spec:** `docs/superpowers/specs/2026-11-27-respuestas-con-estructura-e-historial-design.md`, secciones 3, 4 y 5.

## Global Constraints (Restricciones globales)

- La identidad sale siempre de `/auth/yo` con el token; nunca de un parámetro.
- El historial nunca tumba una respuesta: si no se puede guardar, se responde igual.
- Se conservan los últimos 500 turnos por persona; 50 por página.
- Nada va al almacenamiento del navegador.

## Review Focus (Foco de revisión)

- Que una persona lea o borre el historial de otra (dos usuarios, dos roles con el mismo usuario, centro y sede).
- Archivo ausente, ilegible o de solo lectura; dos procesos escribiendo a la vez.
- Una pregunta que falla (401, 403, 5xx) guardada por error.
- Un asistente sin historial (404) frente a un panel o una app nuevos, y al revés.
- La memoria de seguimiento reconstruida al abrir: solo el último hilo y solo consultas con datos.

---

### Task 1 (Tarea 1): el archivo (`ia/asistente/historial.py`)

`quien(yo)`, `guardar(de, pregunta, respuesta, inicio) -> int | None`, `leer(de, antes, limite) -> {turnos, hayMas}`,
`borrar(de) -> int`, `copiar(salida)`. Pruebas: `ArchivoTests`.

### Task 2 (Tarea 2): las rutas (`ia/asistente/app.py`)

`Pregunta.nueva`, `turnoId` en la respuesta, `_identidad`, `GET` y `DELETE /historial`. Pruebas: `ServicioTests`.

### Task 3 (Tarea 3): despliegue

Carpeta `/datos` en la imagen; volumen `ia_datos` e `IA_HISTORIAL` en `celda/compose.yml` y `centro/compose.borde.yml`;
ruta de nginx con el límite general; copia en `respaldo.sh`.

### Task 4 (Tarea 4): panel

`front/compartido/api/asistente.ts` (`historial`, `borrarHistorial`, `nueva`), `Asistente.tsx` (carga al abrir, «Ver
mensajes anteriores», corte de «Nueva conversación», «Borrar historial»), `Conversacion.tsx` (separador).

### Task 5 (Tarea 5): app

`AsistenteApi.historial()`, `AsistenteRepository.historial()`, carga en `AsistenteViewModel`.

### Task 6 (Tarea 6): documentación

`docs/v2/backend.md` 4.12, `frontend.md`, `movil.md`, `ia/README.md`, `ia/.env.example`.

## Rulings (Decisiones tomadas al construir)

- No se guarda `datos` (el detalle crudo): nadie lo pinta y ocupa. Si se equivoca: una vista futura que lo necesite no
  lo tendría para los turnos viejos.
- En el centro la identidad se pide siempre a ms-central, también cuando la pregunta nombra una sede. Si se equivoca:
  una llamada más por pregunta en el centro.
- La app carga el historial pero no tiene «Nueva conversación» ni «Borrar historial» (no los tenía): se borra desde el
  panel. Si se equivoca: el dueño, que usa la app contra el centro, no puede borrar su historial desde ahí.

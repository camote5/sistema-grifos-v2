# Respuestas con estructura y «mañana» — plan de implementación

**Fecha:** 27/11/26

**Objetivo:** que toda respuesta del asistente llegue y se pinte con estructura, que «mañana» sea un día y que
preguntar por un día responda ese día.

**Arquitectura:** cada consulta arma `bloques` en código con los mismos hechos de su plantilla; el servicio los entrega
junto al texto de siempre (`respuesta`) y, si redactó el modelo, `resumen`. El panel y la app pintan los bloques y, si
no llegan, el texto.

**Stack:** FastAPI (asistente), React (panel), Kotlin/Compose (app).

**Spec:** `docs/superpowers/specs/2026-11-27-respuestas-con-estructura-e-historial-design.md`, secciones 1, 2 y 4.

## Global Constraints (Restricciones globales)

- Ninguna cifra aparece en los bloques sin venir de los hechos; el modelo nunca escribe renglones.
- `respuesta` no cambia: un cliente sin actualizar sigue funcionando.
- Un renglón es una cosa: no lleva listas pegadas con «;».

## Review Focus (Foco de revisión)

- Cifras de la plantilla que falten en los bloques, o al revés.
- «Mañana» como parte del día («en la mañana», «turno mañana») tomada como fecha.
- Una consulta de lo pasado con una fecha futura.
- Respuestas sin bloques (asistente viejo) en el panel y en la app.
- Bloques vacíos o mal formados en la app.

---

### Task 1 (Tarea 1): bloques en cada consulta (`ia/asistente/herramientas.py`)

`Resultado.bloques`, `bloque()`, `bloques_de()`, `texto_de()`; cada consulta arma los suyos. Pruebas en
`ia/pruebas/test_estructura.py` (`CadaConsultaTests`): los números de los bloques están en los hechos y los de la
plantilla están en los bloques.

### Task 2 (Tarea 2): el servicio entrega `bloques` y `resumen`; «mañana»; día suelto

`ia/asistente/app.py` (`_con_manana`, `DE_LO_PASADO`), `conversacion.bloques`, `horario` de un día. Pruebas:
`MananaTests`, `HorarioDeUnDiaTests`, `ServicioTests`.

### Task 3 (Tarea 3): el panel pinta los bloques

`front/compartido/api/asistente.ts`, `front/panel/src/secciones/asistente/{Conversacion,Asistente}.tsx`, `asistente.css`.

### Task 4 (Tarea 4): la app pinta los bloques

`AsistenteApi.kt`, `AsistenteUiState.kt` (`limpios()`), `AsistenteViewModel.kt`, `AsistenteScreen.kt`.

### Task 5 (Tarea 5): documentación

`docs/v2/backend.md` 4.12, `docs/v2/frontend.md`, `docs/v2/movil.md`, `ia/README.md`.

## Rulings (Decisiones tomadas al construir)

- La plantilla en prosa se conserva junto a los bloques (el diseño decía derivarla de ellos): así `respuesta` no
  cambia para clientes viejos ni para las pruebas existentes. Si se equivoca: dos formas de decir lo mismo que hay que
  mantener a la par; `CadaConsultaTests` lo vigila.
- «Mañana» lo resuelve el código sobre el texto de la pregunta y no un periodo nuevo del modelo: no depende de que el
  modelo local lo elija bien.
- Horario de un día: solo ese día si no se nombra a nadie; con una persona, su semana (como antes).

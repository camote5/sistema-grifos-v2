# Retrospectiva del asistente: registrar sus errores y volverlos pruebas

Fecha: 2026-12-02 · Componente: `ia/` · Estado: propuesto, pendiente de aprobación

## Por qué

PetroIA ya detecta sus propios errores: descarta una redacción con cifras sin respaldo, decide por palabras clave
cuando el modelo elige mal, corrige en código un periodo mal entendido. Pero cada uno de esos tropiezos solo deja una
línea en el log del contenedor y se pierde. Nadie sabe cuántas veces falla, en qué tipo de pregunta, ni si un cambio de
modelo o de prompt lo mejoró.

Se quiere que el asistente **documente sus errores** y que **cada error quede como una comprobación** que se vuelve a
correr, para que no pase desapercibido si reaparece.

## Metas

1. Cada tropiezo del asistente queda guardado, clasificado en un árbol de tipos, con lo necesario para entenderlo.
2. Se puede leer ese registro desde fuera de la máquina, con la sesión del dueño, sin entrar por SSH.
3. Los errores se convierten en casos candidatos del banco de preguntas (`ia/evaluacion/banco.json`); los confirmados
   se miden en cada evaluación de un modelo.

## Fuera de alcance

- Lecciones que se inyectan solas en los prompts (etapa posterior, con aprobación).
- Retrospectiva diaria del pronóstico de consumo (es de `analitica/`).
- Pantalla en el panel o en la app. Lo que la persona ve no cambia.
- Reentrenar o ajustar el modelo.

## Lo que haría que esto fuera un fracaso

- Que registrar un error pueda tumbar o demorar una respuesta.
- Que el registro se use para redactar: rompería la regla «el modelo nunca recuerda cifras».
- Que datos reales del negocio (cifras, nombres de trabajadores) terminen en el repositorio.
- Que un caso mal etiquetado entre solo al banco y mida mal a los modelos.

## Enfoques considerados

**Dónde se guarda**

| Enfoque | A favor | En contra |
|---|---|---|
| A. Archivo SQLite propio, `IA_RETROSPECTIVA` (elegido) | Mismo patrón que el historial; no toca el historial de nadie; se borra o rota aparte | Un archivo más en el volumen |
| B. Columnas nuevas en el historial | Sin archivo nuevo | El historial es por persona y se borra con «Borrar historial»; los errores no son de una persona |
| C. Solo logs estructurados | Cero almacenamiento | Se pierden al recrear el contenedor; no se pueden leer desde fuera |

**Cómo entra un error al banco**

| Enfoque | A favor | En contra |
|---|---|---|
| A. Candidatos que una persona confirma (elegido) | El banco sigue siendo confiable; se revisan nombres reales antes de subirlos | Un paso manual |
| B. Entrada automática | «Aprende solo» | El registro no sabe cuál era la respuesta correcta en una elección fallida; un caso mal etiquetado contamina todas las mediciones |

## Etapa 1 · Registro y árbol de errores

### El árbol

Solo entran tropiezos que el código ya detecta hoy; no se agrega ninguna heurística nueva.

| Rama | Tipo | Cuándo se anota (lugar actual en el código) |
|---|---|---|
| `eleccion` | `eleccion_invalida` | El modelo devolvió una elección que no cumple el esquema (`modelo.elegir`) |
| `eleccion` | `por_palabras` | Ningún modelo dio una elección válida y se decidió por palabras clave |
| `eleccion` | `consulta_no_permitida` | Eligió una consulta que ese rol no tiene (`_responder`) |
| `eleccion` | `periodo_corregido` | El código cambió el periodo o la consulta elegidos (`_con_manana`, `_al_horario`) |
| `eleccion` | `sin_respuesta` | Terminó en «fuera de alcance» |
| `redaccion` | `cifra_sin_respaldo` | `no_respaldados` o `piezas_no_respaldadas` devolvieron algo |
| `redaccion` | `texto_vacio` | El modelo redactó vacío |
| `redaccion` | `conversacion_no_aceptable` | Un saludo traía cifras o algo del grifo (`_conversar`) |
| `redaccion` | `aviso_descartado` | Un aviso con cifras sin respaldo o con reparos (`_redactor_de_avisos`) |
| `disponibilidad` | `modelo_no_disponible` | `ModeloNoDisponible` al elegir o al redactar |

`sin_respuesta` no siempre es un error (una pregunta que de verdad no corresponde), pero es de donde salen las consultas
que faltan; por eso se registra y se decide al revisarla.

### Módulo `ia/asistente/retrospectiva.py`

- `anotar(tipo: str, **detalle) -> None`: agrega un tropiezo a la lista de la petición en curso (un `ContextVar`).
  Fuera de una petición no hace nada. La rama se deduce del tipo.
- `empezar() -> None` y `cerrar(pregunta, rol, respuesta) -> None`: `preguntar` y `revisar_avisos` las llaman al
  inicio y al final. `cerrar` guarda en una transacción todos los tropiezos anotados, junto con el contexto.
- `resumen(dias: int = 30) -> dict`: el árbol con cuántos hubo por rama y tipo, por consulta y por modelo, más los
  últimos ejemplos de cada tipo.
- `candidatos(desde: int = 0) -> list[dict]`: ver etapa 2.

Así `modelo.py` y `app.py` solo ganan llamadas `retrospectiva.anotar(...)` junto a los `registro.warning` que ya
existen; ninguna función cambia lo que devuelve.

### Qué se guarda de cada tropiezo

`id`, `cuando`, `rama`, `tipo`, `rol`, `sede`, `pregunta`, `herramienta`, `periodo`, `por` (modelo o palabras),
`modelo`, `detalle` (JSON: las cifras o códigos sin respaldo, el texto descartado recortado a 600 caracteres, la
elección antes y después de la corrección).

- **No se guarda** el usuario (solo el rol) ni los datos de la consulta (`hechos`).
- Se conservan los últimos 5 000; los más viejos se borran al guardar.
- Con `IA_RETROSPECTIVA` vacío no se guarda nada. Si el archivo no se puede abrir o escribir, se registra una
  advertencia y la respuesta sale igual (como el historial).

### Lectura

`GET /api/v1/asistente/retrospectiva?dias=30` devuelve `resumen`. Solo para el rol DUENO, comprobado con su propio
token como el resto del asistente. El asistente sigue sin credenciales propias.

### Configuración y despliegue

- `IA_RETROSPECTIVA=/datos/retrospectiva.db` en `despliegue/celda/compose.yml` y `despliegue/centro/compose.borde.yml`
  (mismo volumen que el historial), en `ia/.env.example` y en `ia/asistente/config.py`.
- Documentación: sección nueva en `docs/v2/backend.md` y una línea en `ia/AGENTS.md`.

## Etapa 2 · De error a caso del banco

### Qué puede proponer el sistema por sí solo

| Tipo de error | Qué propone como respuesta esperada | Confianza |
|---|---|---|
| `periodo_corregido` | La consulta y el periodo ya corregidos por el código | Alta: lo decidió una regla |
| `cifra_sin_respaldo`, `texto_vacio` | La consulta y el periodo con que se respondió | Alta: la elección fue buena, falló la redacción |
| `eleccion_invalida`, `por_palabras` | Lo que decidieron las palabras clave | Media: hay que confirmarlo |
| `sin_respuesta`, `consulta_no_permitida` | `fuera_de_alcance` | Baja: quizá debía ser una consulta |

`candidatos()` devuelve cada pregunta distinta (sin repetir, comparando sin mayúsculas ni tildes) con la forma de un
caso del banco más `motivo`, `confianza` y `veces`.

`GET /api/v1/asistente/retrospectiva/candidatos` los entrega, también solo al DUENO.

### Script `ia/evaluacion/recoger.py`

```
python -m evaluacion.recoger --url https://…/api/v1/asistente/retrospectiva/candidatos   # token en GRIFO_TOKEN
python -m evaluacion.recoger --archivo /ruta/retrospectiva.db                            # o desde el archivo
python -m evaluacion.recoger --incorporar
```

- Sin `--incorporar`: descarga los candidatos, quita los que ya están en el banco y escribe
  `ia/evaluacion/candidatos.json` (ignorado por git), cada uno con `"confirmado": false`.
- La persona revisa ese archivo: corrige `herramienta` y `periodo` si hace falta, cambia nombres reales por ficticios
  y pone `"confirmado": true`.
- Con `--incorporar`: agrega los confirmados a `banco.json` con `"origen": "retrospectiva"` y `"motivo"`, valida el
  banco entero con `puntaje.cargar_banco` y deja en `candidatos.json` solo los no confirmados.
- El token se lee de la variable de entorno y nunca se escribe en disco.

### Cómo se comprueban después

Sin cambios en la medición: `python -m evaluacion.evaluar` ya recorre todo el banco, así que cada error incorporado se
mide en la próxima evaluación de cualquier modelo. El reporte gana una línea: cuántos de los casos que vienen de la
retrospectiva pasan.

Límite conocido: la medición de **redacción** (`--redactar`) solo tiene datos de ejemplo para `ventas` y `tanques`. Un
error de redacción de otra consulta entra al banco y se mide su elección, no su redacción. Ampliar los datos de ejemplo
queda para después.

## Pruebas

`ia/pruebas/test_retrospectiva.py` y ampliación de `test_evaluacion.py`, todas sin red:

- Cada tipo del árbol se anota en su situación (con el modelo simulado que ya usan las pruebas del asistente).
- Una respuesta sin tropiezos no guarda nada.
- Con `IA_RETROSPECTIVA` vacío, o con un archivo que no se puede escribir, la pregunta se responde igual.
- No se guarda el usuario ni los `hechos`; el texto descartado se recorta.
- El tope de 5 000 borra los más viejos.
- El resumen y los candidatos responden 403 a quien no es DUENO y 401 sin sesión.
- `candidatos` no repite preguntas y propone lo de la tabla de arriba.
- `recoger` no duplica casos del banco, no incorpora sin `confirmado` y deja el banco válido.

## Entrega

Dos pull requests a `develop`, en este orden: (1) registro, árbol, endpoint de resumen y despliegue; (2) candidatos,
`recoger.py` y la línea del reporte. El primero ya es útil solo.

## Decisiones tomadas por mí (corrígelas si no van)

- Lee el registro solo el DUENO, no el administrador: el registro mezcla preguntas de todos los que usan esa máquina.
- Tope de 5 000 tropiezos y texto descartado recortado a 600 caracteres.
- `candidatos.json` no se sube al repositorio; al banco solo llega lo revisado.
- La retrospectiva del asistente del centro y la de cada sede son archivos separados, uno por máquina.

# Respuestas con estructura e historial del asistente

**Fecha:** 27/11/26

## Intención

El dueño y el administrador leen las respuestas del asistente en el panel y en la app. Hoy toda respuesta con varios
elementos llega como un párrafo separado por punto y coma («¿quién trabaja mañana?» devolvió la semana de doce personas
en un bloque), y la conversación se pierde al actualizar la página. Se quiere que **toda respuesta tenga estructura** y
que **el historial quede guardado en la VM**.

## Metas, no metas y lo que sería un fracaso

- **Metas:** cada respuesta es un título y renglones cortos, agrupados cuando hace falta; «mañana» se entiende como
  fecha y un día suelto responde ese día; el historial de cada persona se guarda en la VM de su sede (o del centro) y
  vuelve a aparecer al abrir el asistente en el panel o en la app.
- **No metas:** cambiar qué datos consulta cada pregunta; tablas con ordenamiento o gráficos; buscar dentro del
  historial; compartir el historial entre sedes.
- **Fracaso:** que una cifra aparezca en la estructura sin venir de los datos; que una persona vea el historial de
  otra; que un despliegue o un reinicio borre el historial.

## Enfoques

**Estructura de la respuesta**

1. **Bloques armados en código (elegido).** La respuesta trae `bloques`: título, grupos y renglones que arma el código
   con los datos. El panel y la app los pintan con sus propios componentes. El texto `respuesta` se conserva, con saltos
   de línea, para clientes viejos. El modelo, cuando redacta, escribe solo una frase de resumen, verificada como hoy.
2. Markdown en el texto. Exige un intérprete de markdown en el panel y en la app, y el modelo podría escribir
   estructura con cifras que la verificación no espera.
3. Solo saltos de línea. Lo más barato, pero sin títulos ni grupos: no cumple «estructura siempre».

**Dónde vive el historial**

1. **En el propio asistente, en un archivo SQLite sobre un volumen de la VM (elegido).** Es un solo código para las
   sedes y el centro, sin migraciones ni rutas nuevas en la API de la sede ni en ms-central.
2. En PostgreSQL, por la API de la sede y por ms-central. Queda con los respaldos y la alta disponibilidad de la base,
   pero son dos servicios Java, dos migraciones y dos juegos de rutas.

El usuario decidió: estructura siempre, historial en la VM.

## Cómo queda

### 1. Estructura (asistente)

- `Resultado` suma `bloques: list[Bloque]`. Un bloque es `{titulo, grupos: [{titulo | null, renglones: [str]}],
  nota | null}`. Cada consulta arma los suyos desde los mismos `hechos`; `plantilla` pasa a ser esos bloques en texto
  (título, un renglón por línea), así que la verificación de cifras sigue cubriendo todo lo que se muestra.
- La respuesta del servicio suma `bloques` y, si redactó el modelo, `resumen` (la frase verificada). Si la frase no
  pasa la verificación, no hay resumen: los bloques salen igual.
- Conversación, fuera de alcance y avisos: un bloque sin grupos (el texto) y, si aplica, un grupo «Puedo contarte de»
  con un renglón por tema.
- Reglas de forma: un renglón por tanque, persona, comprobante o día; cuando hay un eje natural se agrupa (horario de
  un día: por turno; quiebre del centro: por sede; horario de varios días: por persona); nunca más de una cifra
  principal por renglón sin su etiqueta.

### 2. «Mañana» y el día suelto (asistente)

- Periodo nuevo `manana` (y el seguimiento «¿y mañana?»), válido para horario y quiebre; en las consultas de hechos
  pasados responde que aún no hay datos de ese día.
- Horario de un día suelto: solo ese día, agrupado por turno, con quienes descansan al final. La semana se da cuando
  se pide la semana.

### 3. Historial (asistente)

- Archivo SQLite en `/datos/historial.db` (volumen `ia_datos`; el contenedor sigue de solo lectura salvo ese volumen).
- Un turno guardado: quién (emisor del token + usuario), cuándo, la pregunta y la respuesta completa tal como se
  entregó (texto, bloques, pie, contexto). Los errores no se guardan.
- `GET /api/v1/asistente/historial?antes=&limite=` devuelve los turnos de quien pregunta, del más nuevo hacia atrás
  (50 por página). `DELETE /api/v1/asistente/historial` borra los suyos. La identidad sale siempre de `/auth/yo` con
  su token, nunca de un parámetro.
- Se conservan los últimos 500 turnos por persona.
- «Nueva conversación» ya no borra: corta la memoria de seguimiento (el siguiente turno se marca como inicio) y el
  historial sigue visible. Borrar es una acción aparte, con confirmación.
- Si el archivo no se puede escribir, el asistente responde igual y lo registra: el historial no tumba una respuesta.

### 4. Panel y app

- Pintan `bloques`: título, grupos con su subtítulo y renglones como lista; el resumen arriba si existe. Sin `bloques`
  (asistente viejo) pintan el texto con sus saltos de línea.
- Al abrir cargan el historial; al subir, la página anterior. La memoria de seguimiento se reconstruye con los turnos
  posteriores al último inicio de conversación.
- Botones: «Nueva conversación» y «Borrar historial».

### 5. Despliegue

- Volumen `ia_datos` en el compose de la celda y del borde; `respaldo.sh` copia el archivo del historial.
- La llamada al pronóstico espera 25 s (rama ya preparada, entra en la primera entrega).

## Entregas

1. **Estructura y «mañana»:** asistente, panel y app (más la espera del pronóstico).
2. **Historial en la VM:** asistente, despliegue, panel y app.

## Decisiones de quien lo construye

- SQLite en el asistente y no PostgreSQL (un solo código; el historial de chat no necesita la alta disponibilidad).
- 500 turnos por persona; 50 por página.
- «Nueva conversación» conserva el historial; borrar va aparte.
- El modelo solo escribe el resumen; nunca los renglones.

## Límites

- El historial es de cada sede y del centro por separado: lo que el dueño pregunta en el centro no aparece en una sede.
- El asistente del centro corre en una sola máquina (borde): si esa máquina se pierde sin respaldo, se pierde su
  historial.

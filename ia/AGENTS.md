# AGENTS.md — ia/ (asistente de IA)

Reglas comunes en [`../AGENTS.md`](../AGENTS.md). Diseño en [`../docs/v2/backend.md`](../docs/v2/backend.md), 4.12.

- **El modelo nunca calcula ni recuerda cifras.** Solo elige la consulta y redacta con los datos
  que le pasan los scripts. Toda cifra nueva sale de la API, nunca de la base directa.
- **Toda respuesta del modelo pasa por `verificacion.py`.** No lo desactives: es lo que impide que
  una cifra inventada llegue al dueño.
- Usa el **token de quien pregunta**: el asistente no tiene credenciales propias.
- Las reglas de merma están en `merma.py` y sus umbrales en variables de entorno (`.env.example`).
  Un cambio de regla lleva su prueba en `pruebas/` y se documenta en la sección 4.12.
- Una consulta nueva = una función en `herramientas.py` con su plantilla, su entrada en
  `prompts/elegir.md` y su prueba.
- Dinero y volúmenes como `Decimal`, nunca `float`.
- **Tutorial** (`tutorial.py`, 4.31): las guías del panel se escriben en código, con los rótulos reales de cada
  pantalla; el modelo no las redacta. Una guía nueva lleva sus palabras, su sección y su prueba.
- **Seguimiento** (`seguimiento.py`, 4.32): las sugerencias de una respuesta, lo que se ofrece al no entender y las
  partes de una pregunta compuesta las decide el código. Cada parte se verifica contra sus propios datos. Una
  sugerencia nueva debe caer, por palabras, en una consulta que el rol tenga (hay una prueba que lo comprueba).
- **Retrospectiva** (`retrospectiva.py`, 4.30): cada tropiezo que el código detecta se anota con
  `retrospectiva.anotar(...)`. Es un registro para quien mantiene el asistente: nunca se lee para elegir ni para
  redactar, no guarda el usuario ni los datos de la consulta, y un fallo suyo no tumba una respuesta.
- **Avisos por iniciativa** (`avisos.py`, 4.28): qué se avisa lo deciden reglas fijas; el modelo solo redacta, con sus
  cifras verificadas. Un aviso propone, nunca ordena ni acusa. No hay proceso propio: la revisión la pide el panel o
  la app con el token de quien mira.

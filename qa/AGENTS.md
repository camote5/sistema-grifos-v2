# AGENTS.md — qa/ (pruebas de integración)

Reglas comunes en [`../AGENTS.md`](../AGENTS.md). Detalle en la sección 9 de
[`../docs/estandar-codigo.md`](../docs/estandar-codigo.md).

**Dueño:** Lee Chau

Aquí van las pruebas que recorren **más de una aplicación**: por ejemplo, un despacho registrado
desde la app, cobrado en el panel y reflejado en el reporte. Las pruebas de una sola aplicación
van dentro de su carpeta.

## Reglas

- Cada criterio de aceptación de una historia en Jira se convierte en al menos un caso.
- Nombre que dice qué comprueba: `rechaza_venta_cuando_el_credito_no_alcanza`.
- Estructura preparar, actuar, comprobar.
- Cada prueba prepara sus propios datos; no dependen del orden ni de otras pruebas.
- Un error encontrado se reporta en Jira con: pasos para reproducirlo, resultado esperado y
  resultado obtenido.
- Los PR de `qa/` los revisa cualquier integrante menos Lee.

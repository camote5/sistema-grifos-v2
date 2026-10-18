# qa/ — Pruebas y calidad

Responsable: **Lee Chau Aquino** (QA)

Las pruebas unitarias de cada aplicación viven dentro de su propia carpeta.
Aquí va lo que **cruza las tres aplicaciones**.

| Carpeta | Contenido |
|---|---|
| `integracion/` | Pruebas del flujo completo entre API, web y móvil (GRIFO-67) |
| `casos-prueba/` | Casos de prueba por módulo, cada uno ligado a los criterios de aceptación de su historia |

## Casos de prueba

| Módulo | Historia | Archivo |
|---|---|---|
| Autenticación y permisos | GRIFO-22 | [`casos-prueba/autenticacion.md`](casos-prueba/autenticacion.md) |
| Inventario: stock y mermas | GRIFO-29 | [`casos-prueba/inventario.md`](casos-prueba/inventario.md) |

Las pruebas automatizadas viven en la carpeta de cada aplicación; aquí se documenta qué caso
cubre cada criterio, con qué técnica y en qué archivo.

## Reportar un error

Se crea una historia en Jira enlazada a la historia original, con:
pasos para reproducir, resultado esperado y resultado obtenido.

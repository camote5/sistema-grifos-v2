# AGENTS.md — Sistema de Gestión de Grifos

Instrucciones para asistentes de IA. El estándar completo, con el porqué de cada regla, está en
[`docs/estandar-codigo.md`](docs/estandar-codigo.md). Cada carpeta tiene además su propio
`AGENTS.md` con reglas específicas.

## Proyecto

Monorepo de un sistema para administrar un grifo (estación de servicio). Un **solo modelo de datos**
y una **sola API que escribe** (Spring) en cada instalación; la analítica y la IA solo leen (docs/v2/backend.md
4.16). Desde el 26/11/26 la API puede correr como **celda de una sede** (una instalación por sede, 4.19):

| Carpeta | Qué es | Dueño |
|---|---|---|
| `api/` | API REST, lógica del negocio — Spring Boot 4.2, Java 25 | Manuel Vega |
| `analitica/` | API de analítica, solo lectura — Django 6.1 + DRF, Python 3.14 | Fabian Quispe |
| `movil/` | App del playero — Kotlin 2.2, Jetpack Compose | Mia Castillo |
| `datos/` | Modelo y migraciones — PostgreSQL 17, Flyway | Anders Diaz |
| `qa/` | Pruebas de integración | Lee Chau |
| `ia/` | Asistente de IA del dueño — Python, Ollama local (4.12) | Manuel Vega |
| `precios/` | ms-precios: calcula y publica los precios por sede — Spring Boot 4.2, Java 25 (4.17) | Manuel Vega |
| `central/` | ms-central: sedes, cuenta del dueño y órdenes a las sedes — Spring Boot 4.2, Java 25 (4.20) | Manuel Vega |
| `docs/` | Arquitectura, estándar, manual | Equipo |

## Reglas que nunca se rompen

1. **No modifiques tablas desde el código.** El modelo vive en `datos/migraciones/`. Un cambio de
   modelo es una migración nueva `V<n>__descripcion.sql`; nunca edites una migración existente.
2. **La lógica del negocio va solo en `api/`**, que es lo único que escribe en la base. `analitica/`
   solo lee, y solo el esquema `analitica` (vistas sin datos sensibles). `ms-precios` escribe solo en
   su base `grifo_precios`, nunca en la de la API; `ms-central`, solo en `grifo_central`. **Cada servicio escribe solo en su propia base**: una
   celda nunca toca la base de otra celda ni la del centro. El panel web se rehará en
   React; el Django anterior está en la etiqueta `v2-panel-django`. Diseño y convenciones del
   frontend: [`docs/v2/frontend.md`](docs/v2/frontend.md).
3. **Trabaja solo en la carpeta de la tarea.** Si necesitas cambiar otra carpeta, detente y avisa.
4. **Nada de credenciales en el código.** Variables de entorno, con archivo `.example`.
5. **Dinero y volúmenes con decimales exactos** (`BigDecimal`, `Decimal`, `numeric`), nunca `float`.
6. **No cambies estados en Jira ni cierres sprints.**
7. **No escribas `#done`, `#close` ni `#resolve` en commits**: Jira movería estados solo.
8. **Cambia solo los puntos exactos que se indican.** Agrega o modifica esas líneas; no reescribas
   archivos completos ni toques archivos que el pedido no menciona. Si el cambio obliga a tocar
   otro punto, avisa antes de hacerlo.

## Idioma

- Conceptos del negocio en **español** y **sin tildes ni ñ** en identificadores: `Despacho`,
  `calcularMerma`, `anio`.
- Sufijos técnicos en inglés: `DespachoController`, `DespachoViewModel`, `DespachoRepository`.
- Comentarios, commits, PRs y respuestas al usuario en español.

## Git

- Rama desde `develop` actualizado: `<area>/GRIFO-<n>-<descripcion>` con área `api`, `analitica`,
  `movil`, `datos`, `qa` o `docs`.
- Commit: `GRIFO-<n>: <qué hace>` en minúsculas, máximo 72 caracteres, sin punto final.
- PR hacia `develop`, siguiendo `.github/pull_request_template.md`.
- Merge con **"Create a merge commit"**, nunca squash: conserva la autoría de cada commit.

## Antes de proponer un commit

Prueba en local el área que tocaste. Si las pruebas fallan, no hay commit.

```bash
cd datos && docker compose up -d                # base de datos, necesaria para api/ y analitica/
cd api   && ./mvnw verify
cd analitica && python manage.py test --settings=analitica.settings_pruebas
cd movil && ./gradlew assembleDebug testDebugUnitTest
```

Muestra al usuario la funcionalidad corriendo antes de subir: pasar las pruebas no alcanza.

## Formato

Lo define `.editorconfig`: UTF-8, fin de línea LF, 4 espacios (2 en YAML, JSON, XML y HTML).
Los scripts `gradlew`, `mvnw` y `*.sh` necesitan permiso de ejecución en Git.

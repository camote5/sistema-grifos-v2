# Sistema de Gestión de Grifos

Monorepo del proyecto GRIFO. Un solo modelo de datos y una sola API que escribe (Spring); la analítica
solo lee. La API puede desplegarse como **celda de una sede** (una instalación por sede,
[`docs/v2/backend.md`](docs/v2/backend.md) 4.19). El frontend web se rehará en React ([`docs/v2/frontend.md`](docs/v2/frontend.md)).

| Carpeta | Contenido | Responsable |
|---|---|---|
| `api/` | API REST — Spring Boot + Java 25 | Manuel Vega (Backend) |
| `analitica/` | API de analítica, solo lectura — Django + DRF | Fabian Quispe (Web) |
| `front/` | Terminal de playa y panel del administrador — React | Por asignar |
| `movil/` | App de playeros — Kotlin + Compose | Mia Castillo (Móvil) |
| `datos/` | Modelo ER, migraciones y datos de prueba | Anders Diaz (Datos) |
| `qa/` | Pruebas de integración y casos de prueba | Lee Chau (QA) |
| `ia/` | Asistente de IA del dueño — Python + Ollama local (nube opcional); predice el quiebre de stock con la analítica | Manuel Vega (Backend) |
| `precios/` | ms-precios: precios de combustible por sede — Spring Boot + Java 25 | Manuel Vega (Backend) |
| `central/` | ms-central: sedes, cuenta del dueño y órdenes a las sedes — Spring Boot + Java 25 | Manuel Vega (Backend) |
| `docs/` | Arquitectura, estándar de código, manual | Equipo |

## Cómo trabajamos

El tablero está en Jira, proyecto **GRIFO**. Cada historia se trabaja en su propia rama y se
integra por pull request. Nadie sube directo a `main`.

### Ramas

- `main` — estable. Solo recibe merges desde `develop` (acuerdo del equipo: en un repositorio
  privado gratuito GitHub no permite protegerla técnicamente).
- `develop` — integración. Aquí llega el trabajo terminado de cada sprint.
- Ramas de trabajo: un prefijo por área y la clave de la historia.

```
api/GRIFO-18-login-api
analitica/GRIFO-20-reporte-de-ventas
movil/GRIFO-21-login-kotlin
datos/GRIFO-12-modelo-er
qa/GRIFO-22-pruebas-auth
```

### Flujo para cada historia

```bash
git checkout develop && git pull
git checkout -b api/GRIFO-18-login-api
# ... trabajas y commiteas ...
git push -u origin api/GRIFO-18-login-api
gh pr create --base develop    # o desde la web de GitHub
```

Al abrir el PR, **pide la revisión al responsable de la carpeta** (ver `.github/CODEOWNERS`): en un
repositorio privado gratuito GitHub no la asigna solo. Si el autor es el responsable, revisa otra
persona. El revisor aprueba con *Review changes → Approve* y se fusiona con **Create a merge commit**.
Cuando el PR se fusiona, la rama se borra y la historia pasa a **Finalizada** en Jira, para que el
tablero y el código digan lo mismo.

Si una historia depende de otra que aún no se fusiona, su rama sale de la rama de la que depende y
el PR indica el orden de fusión.

### Mensajes de commit

Empiezan con la clave de la historia:

```
GRIFO-18: implementar registro de usuarios en la API
```

## Levantar cada aplicación

Cada carpeta tiene su propio README con los pasos. Resumen:

- **api/** — Java 25 + Maven → `./mvnw spring-boot:run` (puerto 8080)
- **analitica/** — Python 3.14 + Postgres → `python manage.py runserver 8090` (ver `analitica/README.md`)
- **front/** — Node 26 + pnpm → `cd front && pnpm install && pnpm --filter @grifo/panel dev` (puerto 5173; ver `front/AGENTS.md`)
- **movil/** — Android Studio: abrir la carpeta `movil/`, **no** la raíz del repo

## Demo en línea

La demo corre en el servidor del equipo y **se actualiza sola desde GitHub**: lo que se fusiona en
`develop` queda publicado en 1 a 3 minutos (el servidor revisa GitHub cada minuto, construye y
reinicia; si un commit no compila o no arranca sano, la demo sigue con la versión anterior).

- Qué versión está publicada: `/version.json` en la URL de la demo (commit, mensaje y hora).
- Máquinas, puertos, reglas de las entradas y cómo conectar la app móvil: [`despliegue/README.md`](despliegue/README.md).
- Pruebas de rendimiento y sus resultados: [`test-rendimiento/`](test-rendimiento/).
- El flujo de trabajo no cambia: rama → PR a `develop` → CI en verde → merge. Con el merge, a la demo.
- Antes de fusionar, el CI debe estar en verde: un commit que rompe la compilación no se publica,
  pero bloquea los siguientes hasta que se corrija.

## Equipo

| Integrante | Rol | GitHub |
|---|---|---|
| Manuel Vega | Backend y API | [@camote5](https://github.com/camote5) |
| Mia Castillo | Móvil (Kotlin) | [@mia851](https://github.com/mia851) |
| Fabian Quispe | Web (Django) | [@20fabian](https://github.com/20fabian) |
| Anders Diaz | Datos e integraciones | [@Anders142](https://github.com/Anders142) |
| Lee Chau Aquino | QA | [@leechau-code](https://github.com/leechau-code) |

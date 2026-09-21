# Sistema de Gestión de Grifos

Monorepo del proyecto GRIFO. Tres aplicaciones que comparten una sola API y un solo modelo de datos.

| Carpeta | Contenido | Responsable |
|---|---|---|
| `api/` | API REST — Spring Boot + Java 21 | Manuel Vega (Backend) |
| `web/` | Panel administrativo — Django | Fabian Quispe (Web) |
| `movil/` | App de playeros — Kotlin + Compose | Mia Castillo (Móvil) |
| `datos/` | Modelo ER, migraciones y datos de prueba | Anders Diaz (Datos) |
| `qa/` | Pruebas de integración y casos de prueba | Lee Chau (QA) |
| `docs/` | Arquitectura, estándar de código, manual | Equipo |

## Cómo trabajamos

El tablero está en Jira, proyecto **GRIFO**. Cada historia se trabaja en su propia rama y se
integra por pull request. Nadie sube directo a `main`.

### Ramas

- `main` — estable, protegida. Solo recibe merges desde `develop`.
- `develop` — integración. Aquí llega el trabajo terminado de cada sprint.
- Ramas de trabajo: un prefijo por área y la clave de la historia.

```
api/GRIFO-18-login-api
web/GRIFO-20-pantalla-login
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

Al abrir el PR, GitHub asigna automáticamente al revisor de esa carpeta (ver `.github/CODEOWNERS`).
Cuando el PR se aprueba y se fusiona, la rama se borra y la historia pasa a **En revisión** en Jira.

### Mensajes de commit

Empiezan con la clave de la historia:

```
GRIFO-18: implementar registro de usuarios en la API
```

## Levantar cada aplicación

Cada carpeta tiene su propio README con los pasos. Resumen:

- **api/** — Java 21 + Maven → `./mvnw spring-boot:run` (puerto 8080)
- **web/** — Python 3.14 + Postgres → `python manage.py runserver` (puerto 8000)
- **movil/** — Android Studio: abrir la carpeta `movil/`, **no** la raíz del repo

## Equipo

| Integrante | Rol | GitHub |
|---|---|---|
| Manuel Vega | Backend y API | [@camote5](https://github.com/camote5) |
| Mia Castillo | Móvil (Kotlin) | [@mia851](https://github.com/mia851) |
| Fabian Quispe | Web (Django) | [@20fabian](https://github.com/20fabian) |
| Anders Diaz | Datos e integraciones | [@Anders142](https://github.com/Anders142) |
| Lee Chau Aquino | QA | [@leechau-code](https://github.com/leechau-code) |

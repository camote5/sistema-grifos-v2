# Sistema de Gestión de Grifos

Monorepo del proyecto GRIFO. Tres aplicaciones que comparten una sola API y un solo modelo de datos.

| Carpeta | Contenido | Responsable |
|---|---|---|
| `api/` | API REST — Spring Boot + Java 21 | Manuel Vega (Backend) |
| `web/` | Panel administrativo — Django | Fabian Quispe (Web) |
| `movil/` | App de playeros — Kotlin + Compose | Mia Castillo (Móvil) |
| `datos/` | Modelo ER, migraciones y datos de prueba | Anders Diaz (Datos) |
| `qa/` | Pruebas de integración y casos de prueba | Lee Chau (QA) |
| `ia/` | Asistente de IA del dueño — Python + Ollama local | Manuel Vega (Backend) |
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

- **api/** — Java 21 + Maven → `./mvnw spring-boot:run` (puerto 8080)
- **web/** — Python 3.14 + Postgres → `python manage.py runserver` (puerto 8000)
- **movil/** — Android Studio: abrir la carpeta `movil/`, **no** la raíz del repo

## Demo en línea

La demo corre en el servidor del equipo y **se actualiza sola desde GitHub**: lo que se fusiona en
`develop` queda publicado en 1 a 3 minutos (el servidor revisa GitHub cada minuto, construye y
reinicia; si un commit no compila o no arranca sano, la demo sigue con la versión anterior).

- Qué versión está publicada: `/version.json` en la URL de la demo (commit, mensaje y hora).
- El flujo de trabajo no cambia: rama → PR a `develop` → CI en verde → merge. Con el merge, a la demo.
- Antes de fusionar, el CI debe estar en verde: un commit que rompe la compilación no se publica,
  pero bloquea los siguientes hasta que se corrija.

### Cómo funciona el despliegue (para personas y agentes de IA)

- **Dónde:** https://camo-system-product-name.tail89e92f.ts.net. Corre con Docker en el equipo de
  camote5 (db, api, web, ia y nginx) y sale a internet por Tailscale Funnel. Si ese equipo está
  apagado o sin internet, la demo no se ve ni se actualiza; al volver, se pone al día sola.
- **Qué se despliega:** una sola rama, la de `GRIFO_RAMA` en el servidor (normalmente `develop`).
  Cada minuto el servidor revisa GitHub y, si hay commits nuevos en esa rama: respalda la base y las
  imágenes, construye, levanta y espera a que todo quede sano. Si no arranca sano, vuelve solo a la
  versión anterior; un commit que no construye no se reintenta (el siguiente sí).
- **Cómo publicar:** nunca con push directo a `develop` ni a `main`. Rama `<area>/v2-<descripcion>`
  desde `develop` → PR a `develop` → CI en verde → «Create a merge commit». Con el merge, en uno a
  tres minutos está en línea. Para probar una rama antes de fusionarla, pídele a camote5 que apunte
  `GRIFO_RAMA` a esa rama; después vuelve a `develop`.
- **Comprobar qué está publicado:** `/version.json` (rama, commit, mensaje, autor y hora). El
  registro de cada despliegue está en el servidor (`logs/autodespliegue.log`).
- **Migraciones:** Flyway las aplica al arrancar la API y **no se deshacen** si se vuelve a una
  versión anterior. Una migración ya fusionada o aplicada en la demo no se edita nunca: se escribe
  una nueva. El CI aplica las migraciones con `psql` en *autocommit* (sentencia por sentencia), no
  con Flyway: lo que dependa de una transacción —por ejemplo `CREATE TEMPORARY TABLE … ON COMMIT
  DROP`— falla en el CI aunque funcione en la API.
- **Datos:** la base de la demo tiene datos de prueba ficticios y se respalda cifrada cada día y
  antes de cada despliegue. El cargador `datos/semillas/banco_de_pruebas.py` la puebla por la API.
- **Entradas (un solo enlace):** la dirección normal es la de las **terminales** de playa (registro
  del equipo, ingreso con PIN, ventas). El panel del **administrador y el dueño** solo se abre en el
  navegador que entró una vez por una URL secreta que tiene camote5; fuera de ella, `/panel/`
  responde 404. La API completa (que usa la app Android) está en `/api/`. Detalle: `docs/v2/backend.md`, 4.1.
- **Lo que un agente no puede hacer desde su máquina:** no tiene acceso al servidor ni a sus
  secretos (`.env`), ni debe pedirlos. Si un cambio necesita tocar el despliegue (nginx, compose,
  variables), lo describe en el PR y lo aplica camote5.

## Equipo

| Integrante | Rol | GitHub |
|---|---|---|
| Manuel Vega | Backend y API | [@camote5](https://github.com/camote5) |
| Mia Castillo | Móvil (Kotlin) | [@mia851](https://github.com/mia851) |
| Fabian Quispe | Web (Django) | [@20fabian](https://github.com/20fabian) |
| Anders Diaz | Datos e integraciones | [@Anders142](https://github.com/Anders142) |
| Lee Chau Aquino | QA | [@leechau-code](https://github.com/leechau-code) |

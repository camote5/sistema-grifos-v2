# Estándar de código — Sistema de Gestión de Grifos

Historia **GRIFO-16**. Reglas comunes para todo el equipo y para los asistentes de IA que
trabajen en este repositorio. Si una regla de aquí choca con una costumbre personal, gana
la regla; si choca con algo que no tiene sentido, se propone el cambio por pull request.

Este documento explica el **qué** y el **porqué**. La versión corta y directa para agentes
de IA está en [`AGENTS.md`](../AGENTS.md) y en el `AGENTS.md` de cada carpeta.

**Contenido**

1. [Principios](#1-principios)
2. [Idioma y nombres](#2-idioma-y-nombres)
3. [Formato](#3-formato)
4. [Git: ramas, commits y pull requests](#4-git-ramas-commits-y-pull-requests)
5. [API — Spring Boot](#5-api--spring-boot)
6. [Panel web — Django](#6-panel-web--django)
7. [App móvil — Kotlin y Jetpack Compose](#7-app-móvil--kotlin-y-jetpack-compose)
8. [Base de datos — PostgreSQL](#8-base-de-datos--postgresql)
9. [Pruebas](#9-pruebas)
10. [Seguridad](#10-seguridad)
11. [Definición de terminado](#11-definición-de-terminado)

---

## 1. Principios

Las reglas de este documento salen de cinco ideas. Cuando algo no esté cubierto, decide
con ellas.

1. **Una sola fuente de verdad.** El modelo de datos vive en `datos/migraciones/`; las
   reglas del negocio, en la API. Nada se duplica en otra capa.
2. **El código se lee más de lo que se escribe.** Un nombre claro vale más que un comentario;
   una función corta, más que una lista de comentarios.
3. **Cada carpeta tiene dueño.** Cambiar la carpeta de otra persona sin avisarle bloquea su
   trabajo, aunque el cambio sea correcto.
4. **Si no está probado, no está hecho.** Probado en local antes de subir, y con el CI en
   verde antes de fusionar.
5. **Lo simple primero.** Se agrega una capa, una librería o un patrón cuando resuelve un
   problema que ya existe, no uno que tal vez aparezca.

---

## 2. Idioma y nombres

### Idioma

| Qué | Idioma | Ejemplo |
|---|---|---|
| Conceptos del negocio | **Español** | `Despacho`, `turno_caja`, `calcularMerma()` |
| Sufijos técnicos del framework | Inglés, como los usa el framework | `DespachoController`, `DespachoViewModel` |
| Comentarios, documentación, commits, PRs | Español | `// El precio vigente es el que no tiene fecha de fin` |
| Identificadores | **Sin tildes ni ñ** | `anio`, `contometro`, `numero` — nunca `año` ni `contómetro` |

**Por qué el dominio en español:** el negocio del grifo se habla en español (isla, surtidor,
playero, arqueo, merma). Traducirlo obliga a todos a mantener un diccionario mental y genera
nombres ambiguos. **Por qué los sufijos en inglés:** son parte del vocabulario del framework
(`Controller`, `Repository`, `ViewModel`) y cualquier desarrollador los reconoce al instante.

**Por qué sin tildes:** algunos compiladores y herramientas aceptan identificadores con tildes,
otros no, y las búsquedas fallan cuando alguien escribe sin ellas. En el texto (comentarios,
mensajes al usuario, documentación) sí se usan tildes normalmente.

### Nombres por lenguaje

| Elemento | Java / Kotlin | Python | SQL |
|---|---|---|---|
| Clases | `PascalCase` — `PrecioProducto` | `PascalCase` — `PrecioProducto` | — |
| Funciones y métodos | `camelCase` — `registrarDespacho()` | `snake_case` — `registrar_despacho()` | — |
| Variables | `camelCase` — `totalGalones` | `snake_case` — `total_galones` | — |
| Constantes | `MAYUSCULAS_CON_GUION` — `IGV` | `MAYUSCULAS_CON_GUION` | — |
| Paquetes / módulos | minúsculas, sin guiones — `despacho` | `snake_case` — `tablero` | — |
| Tablas y columnas | — | — | `snake_case`, singular — `lectura_contometro` |
| Archivos de recursos Android | `snake_case` — `ic_isla.xml` | — | — |

### Nombres que dicen lo que hacen

- **Booleanos como pregunta:** `estaActivo`, `tieneCredito`, `esValido` — nunca `flag` ni `estado`.
- **Funciones como verbo:** `calcularStock()`, `cerrarTurno()` — nunca `stock()` ni `procesar()`.
- **Colecciones en plural:** `despachos`, `turnos`.
- **Unidades en el nombre cuando no son obvias:** `volumenGal`, `montoSoles`, `timeoutSegundos`.
- **Sin abreviaturas inventadas:** `cantidad`, no `cant`; `precioUnitario`, no `pu`.

### Paquetes raíz

Cada aplicación conserva el suyo; no se renombran:

| Aplicación | Paquete raíz |
|---|---|
| `api/` | `pe.edu.tecsup.grifo` |
| `movil/` | `com.tecsup.grifo.movil` |

---

## 3. Formato

El formato no se discute: lo decide `.editorconfig`, en la raíz del repositorio.
IntelliJ, Android Studio y PyCharm lo respetan sin instalar nada. **VS Code necesita la
extensión [EditorConfig for VS Code](https://marketplace.visualstudio.com/items?itemName=EditorConfig.EditorConfig)**,
que se instala una sola vez.

| Regla | Valor | Por qué |
|---|---|---|
| Codificación | UTF-8 | Tildes y ñ en textos y comentarios |
| Fin de línea | **LF** | El CI corre en Linux; CRLF de Windows rompe scripts como `gradlew` |
| Línea final | Siempre | Diffs más limpios |
| Espacios al final de línea | Se eliminan | Diffs más limpios |
| Sangría | 4 espacios en Java, Kotlin, Python y SQL · 2 en YAML, JSON, XML y HTML | Convenciones de cada lenguaje |
| Largo de línea | 120 en Java y Kotlin · 88 en Python | Estándar de IntelliJ y de Ruff/Black |

**Formateadores recomendados** (cuando el equipo los adopte, se agregan al CI):

- **Java:** el formateador de IntelliJ con la configuración por defecto.
- **Python:** [Ruff](https://docs.astral.sh/ruff/), que formatea y revisa estilo PEP 8.
- **Kotlin:** [ktlint](https://pinterest.github.io/ktlint/) con el estilo oficial de Kotlin
  (`kotlin.code.style=official`, que ya está en `gradle.properties`).

**Scripts ejecutables.** `gradlew`, `mvnw` y cualquier `.sh` deben tener permiso de
ejecución en Git. Si trabajas en Windows, al agregar uno:

```bash
git update-index --chmod=+x ruta/al/archivo
```

---

## 4. Git: ramas, commits y pull requests

### Ramas

```
main       estable; solo recibe merges desde develop
develop    integración; aquí llega cada historia terminada
<area>/GRIFO-<n>-<descripcion-corta>    una rama por historia
```

| Prefijo | Para |
|---|---|
| `api/` | Cambios en la API |
| `web/` | Cambios en el panel Django |
| `movil/` | Cambios en la app |
| `datos/` | Migraciones y modelo |
| `qa/` | Pruebas de integración |
| `docs/` | Documentación que no pertenece a un área |

Ejemplo: `movil/GRIFO-36-seleccion-isla`. Siempre desde `develop` actualizado:

```bash
git checkout develop && git pull
git checkout -b movil/GRIFO-36-seleccion-isla
```

### Commits

```
GRIFO-36: pantalla de selección de isla y surtidor

El playero elige la isla y el surtidor antes de registrar despachos.
La lista de islas se pide a la API y se guarda en el ViewModel.
```

- **Primera línea:** `GRIFO-<n>: ` + qué hace el cambio, en minúsculas, **máximo 72 caracteres**,
  sin punto final.
- **Cuerpo** (opcional, tras una línea en blanco): el porqué, no el cómo.
- **Un commit, una idea.** Si el mensaje necesita un "y además", probablemente son dos commits.
- **Nunca** escribas `#done`, `#close` ni `#resolve` en un commit: Jira está conectado a GitHub y
  movería estados solo. Los estados los mueve cada persona.

### Pull requests

- **Uno por historia**, siempre hacia `develop`.
- **Pequeños:** apunta a menos de 400 líneas cambiadas. Un PR grande no se revisa, se aprueba a ciegas.
- **La descripción** sigue la plantilla (`.github/pull_request_template.md`): qué incluye, cómo
  probarlo y qué verificaste.
- **Revisión:** al menos **una aprobación** de alguien que no sea el autor. El revisor natural es
  el dueño de la carpeta según `.github/CODEOWNERS`; si el autor es el dueño, revisa otra persona.
  GitHub no asigna revisores solo en este repositorio: pídelo a mano.
- **CI en verde** antes de fusionar. Sin excepciones.
- **Fusionar con "Create a merge commit"**, no con squash: así cada commit conserva a su autor y
  todos figuran como contribuyentes.
- Después de fusionar, **borra la rama**.

---

## 5. API — Spring Boot

Java 25 · Spring Boot 4.2 · Maven · Flyway · PostgreSQL

### Estructura: por funcionalidad, no por capa

Cada funcionalidad del negocio es un paquete con todo lo suyo adentro. Es la organización que
recomienda la comunidad de Spring para aplicaciones medianas: al trabajar en despachos, todo lo
que necesitas está en una carpeta.

```
pe.edu.tecsup.grifo
├── despacho/
│   ├── DespachoController.java      recibe HTTP, valida, delega
│   ├── DespachoService.java         reglas del negocio y transacciones
│   ├── DespachoRepository.java      acceso a datos (Spring Data JPA)
│   ├── Despacho.java                entidad JPA
│   └── dto/
│       ├── RegistrarDespachoRequest.java
│       └── DespachoResponse.java
├── tanque/
├── venta/
├── comun/                           errores, utilidades, configuración compartida
└── salud/
```

Nunca `controllers/`, `services/`, `repositories/` con todas las clases mezcladas.

### Capas y responsabilidades

| Capa | Hace | No hace |
|---|---|---|
| **Controller** | Recibe la petición, valida con `@Valid`, llama al servicio, devuelve la respuesta | Lógica del negocio, acceso a datos |
| **Service** | Reglas del negocio, transacciones (`@Transactional`), coordina repositorios | Conocer HTTP (`HttpServletRequest`, códigos de estado) |
| **Repository** | Consultas a la base | Reglas del negocio |

### Reglas

- **Inyección por constructor**, nunca `@Autowired` sobre atributos. Con un solo constructor,
  Spring lo usa sin anotación.
- **DTOs como `record`** para entrada y salida. **Nunca se devuelve una entidad JPA** en un
  endpoint: expone columnas internas y acopla la API a la base.
- **Dinero y volúmenes con `BigDecimal`**, nunca `double` ni `float`. `0.1 + 0.2` no da `0.3` en
  `double`, y en una caja eso es un descuadre.
- **Fechas con `OffsetDateTime`** o `Instant`, que corresponden a `timestamptz`. Zona del negocio:
  `America/Lima`.
- **Hibernate en `ddl-auto=none`.** Las tablas las crea Flyway desde `datos/migraciones/`.
- **Nada de `System.out.println`**: usa el logger (`private static final Logger log = ...`).

### Convenciones REST

| Regla | Ejemplo |
|---|---|
| Recursos en plural y en español | `/api/v1/despachos`, `/api/v1/tanques` |
| Recursos anidados solo un nivel | `/api/v1/tanques/{id}/mediciones` |
| Versión en la ruta para endpoints de negocio | `/api/v1/...` (el de salud queda en `/api/salud`) |
| El verbo lo pone el método HTTP, no la URL | `POST /api/v1/despachos`, nunca `/api/v1/crearDespacho` |
| JSON en `camelCase` | `{"precioUnitario": 16.50}` |
| Listas paginadas | `GET /api/v1/ventas?page=0&size=20` |

**Códigos de estado:**

| Código | Cuándo |
|---|---|
| `200 OK` | Lectura o actualización correcta |
| `201 Created` | Recurso creado, con cabecera `Location` |
| `204 No Content` | Eliminación o acción sin cuerpo de respuesta |
| `400 Bad Request` | Datos mal formados o que no pasan la validación |
| `401 Unauthorized` | Sin token o token inválido |
| `403 Forbidden` | El rol no tiene permiso |
| `404 Not Found` | El recurso no existe |
| `409 Conflict` | Choca con el estado actual: despacho ya cobrado, turno ya abierto |
| `422 Unprocessable Entity` | Datos válidos que rompen una regla: crédito insuficiente |

**Errores con formato estándar** ([RFC 9457, Problem Details](https://www.rfc-editor.org/rfc/rfc9457)),
que Spring trae con `ProblemDetail`. Todas las aplicaciones clientes leen el mismo formato:

```json
{
  "type": "about:blank",
  "title": "Crédito insuficiente",
  "status": 422,
  "detail": "El cliente 20500000001 tiene S/ 35.00 disponibles y la venta es de S/ 165.00"
}
```

Se manejan en un solo lugar, una clase `@RestControllerAdvice` en `comun/`.

---

## 6. Panel web — Django (retirado)

> El panel Django se retiró el 20/11/26 (etiqueta `v2-panel-django`) y se rehace en React. Las
> convenciones del frontend nuevo están en [`v2/frontend.md`](v2/frontend.md). Esta sección queda como
> referencia; las reglas de Python (PEP 8, tipos, `Decimal`) siguen valiendo para `analitica/` e `ia/`.

Python 3.14 · Django 6.1

### El panel es un cliente de la API

Las **operaciones del negocio** (registrar, cobrar, cerrar un turno) se hacen **llamando a la
API**, no escribiendo en la base desde Django. El panel puede **leer** la base directamente
solo para mostrar catálogos y reportes, mediante modelos con **`managed = False`**.

**Por qué:** si Django escribiera en la base, las reglas del negocio (crédito, stock, arqueo)
tendrían que programarse dos veces, en Java y en Python, y tarde o temprano dejarían de coincidir.

### Estructura

```
web/
├── panel/                  configuración del proyecto
├── tablero/                inicio, salud y modelos compartidos
├── inventario/             una app por módulo del negocio
├── caja/
├── reportes/
├── plantillas/<app>/       plantillas con el nombre de la app como carpeta
└── estaticos/
```

- **Una app de Django por módulo del negocio**, no una app gigante.
- **Llamadas a la API en un solo módulo** por app (`cliente_api.py`), con **timeout siempre**:
  una llamada sin timeout puede colgar el panel entero.
- **URLs con nombre y espacio de nombres:** `{% url 'caja:cerrar_turno' %}`, nunca rutas escritas a mano.
- **Formularios de Django** para validar lo que escribe el usuario, aunque después se envíe a la API.
- **Vistas basadas en funciones** para pantallas simples; **basadas en clases** para listados y
  mantenimientos, donde Django ya resuelve la mitad.

### Reglas

- **PEP 8**, verificado con Ruff.
- **Anotaciones de tipo** en funciones nuevas: `def calcular_total(ventas: list[Venta]) -> Decimal:`
- **`Decimal` para dinero**, nunca `float`.
- **Configuración por variables de entorno**, con `.env.example` como referencia. `DEBUG=False` en
  cualquier despliegue.
- **Nunca desactivar CSRF.**
- **Textos al usuario en las plantillas**, no armados en las vistas.

---

## 7. App móvil — Kotlin y Jetpack Compose

Kotlin 2.2 · Jetpack Compose · AGP 9.3 · minSdk 26 · compileSdk 37

La arquitectura sigue la [Guía de arquitectura de apps de Android](https://developer.android.com/topic/architecture),
que es la recomendación oficial de Google.

### Una sola Activity, pantallas en Compose

La app tiene **una única `MainActivity`**. Cada pantalla es una función `@Composable`, y se
navega entre ellas con **Navigation Compose**.

**Sobre los Fragments:** "una Activity con muchos Fragments" fue la práctica recomendada con el
sistema de Views (XML). Con Jetpack Compose **no se usan Fragments**: su papel lo cumplen los
destinos de navegación, que son composables. El principio de fondo, una sola Activity, es el mismo.

**Por qué una sola Activity:** la navegación, el estado compartido y las animaciones entre
pantallas se manejan en un solo lugar, y el sistema operativo no tiene que recrear ventanas
enteras al cambiar de pantalla.

### Arquitectura en capas: MVVM con flujo de datos unidireccional

```
┌────────────────────────── Capa de UI ───────────────────────────┐
│  DespachoScreen (@Composable)  ◄── estado ──  DespachoViewModel  │
│                                ── eventos ──►                    │
└──────────────────────────────────────┬───────────────────────────┘
                                       │
┌──────────────────── Capa de datos ───▼───────────────────────────┐
│  DespachoRepository  ──►  API (Retrofit)   ·   base local (Room) │
└──────────────────────────────────────────────────────────────────┘
```

- **Los datos bajan, los eventos suben.** El ViewModel expone un estado (`StateFlow<UiState>`) y
  la pantalla lo dibuja. Cuando el usuario toca algo, la pantalla llama a una función del
  ViewModel; nunca cambia el estado por su cuenta.
- **El ViewModel no conoce la vista** ni guarda referencias a `Context` o a composables.
- **El Repository es la única puerta a los datos.** La pantalla no sabe si un despacho vino de la
  API o de la base local.
- **Capa de dominio (casos de uso) solo si hace falta**: cuando una lógica se repite entre
  ViewModels. No se crea por adelantado.

### Estructura

```
com.tecsup.grifo.movil
├── MainActivity.kt
├── navegacion/            rutas y NavHost
├── ui/
│   ├── theme/
│   ├── componentes/       composables reutilizables
│   └── despacho/
│       ├── DespachoScreen.kt
│       ├── DespachoViewModel.kt
│       └── DespachoUiState.kt
├── datos/
│   ├── remoto/            Retrofit: interfaces de la API y DTOs
│   ├── local/             Room: entidades y DAOs
│   └── DespachoRepository.kt
└── di/                    inyección de dependencias
```

### Nombres

| Qué | Sufijo | Ejemplo |
|---|---|---|
| Pantalla | `Screen` | `SeleccionIslaScreen` |
| ViewModel | `ViewModel` | `SeleccionIslaViewModel` |
| Estado de la pantalla | `UiState` | `SeleccionIslaUiState` |
| Repositorio | `Repository` | `DespachoRepository` |
| Interfaz de Retrofit | `Api` | `DespachoApi` |
| Entidad de Room | `Entity` | `DespachoEntity` |

### Librerías de referencia

Son las recomendadas por Google para cada necesidad. Se agregan cuando la historia las pida:

| Necesidad | Librería | Historia |
|---|---|---|
| Navegación | Navigation Compose, con rutas tipadas (`@Serializable`) | GRIFO-35 |
| Llamadas HTTP | Retrofit + OkHttp (ya incluidas) | GRIFO-38 |
| Asincronía | Coroutines y Flow (ya incluidas) | — |
| Guardado sin conexión | Room | GRIFO-40 |
| Sincronización en segundo plano | WorkManager | GRIFO-40 |
| Inyección de dependencias | Hilt | Cuando haya más de un repositorio |
| Sesión guardada | DataStore | GRIFO-21 |

### Reglas

- **Composables sin estado propio cuando se pueda** (*state hoisting*): reciben datos y funciones
  como parámetros, y así se pueden previsualizar y probar.
- **`@Preview` en cada pantalla**, con datos de ejemplo.
- **Nunca `GlobalScope`.** Las corrutinas del ViewModel van en `viewModelScope`.
- **Textos al usuario en `strings.xml`**, nunca escritos en el código.
- **Versiones de librerías en `gradle/libs.versions.toml`**, nunca en `build.gradle.kts`.
- **`minSdk = 26`** (Android 8), para que funcione en los celulares que usa un grifo.
- **La URL de la API sale de `BuildConfig`**, definida en `local.properties`, que no se sube.

---

## 8. Base de datos — PostgreSQL

El modelo está en [`datos/modelo-er.md`](../datos/modelo-er.md). Estas reglas aplican a cada
migración nueva.

| Regla | Ejemplo |
|---|---|
| Tablas en `snake_case` y **singular** | `venta_detalle`, no `ventas_detalles` |
| Clave primaria `id` | `id bigserial primary key` |
| Clave foránea `<tabla>_id` | `turno_caja_id` |
| Fechas con zona horaria | `timestamptz`, nunca `timestamp` |
| Dinero | `numeric(12,2)` |
| Volúmenes en galones | `numeric(12,3)` |
| Estados y tipos | `varchar` con `CHECK`, no `ENUM` de Postgres |
| Campos obligatorios | `not null` explícito |

### Migraciones

- **Una migración por cambio**, en `datos/migraciones/`, con el formato de Flyway:
  `V<n>__<descripcion>.sql` → `V2__agregar_vales_consumo.sql`.
- **Una migración aplicada nunca se modifica.** Si hay un error, se corrige con una migración nueva.
  Modificar una ya aplicada hace que Flyway rechace el arranque en todas las máquinas.
- **Las revisa Anders**, porque afectan a las tres aplicaciones a la vez.
- **Se prueban sobre una base vacía** antes de subir: `docker compose down -v && docker compose up -d`.

---

## 9. Pruebas

### Qué se prueba en cada capa

| Capa | Tipo de prueba | Herramienta |
|---|---|---|
| API — reglas del negocio | Unitaria del servicio | JUnit 5 + Mockito |
| API — endpoints | De controlador | `@WebMvcTest` |
| API — consultas | Contra la base | `@DataJpaTest` o `@SpringBootTest` |
| Panel | De vistas y formularios | `django.test.TestCase` |
| App — ViewModels y repositorios | Unitaria | JUnit + Coroutines Test |
| App — pantallas | Instrumentada | Compose UI Test |
| Sistema completo | Integración y aceptación | `qa/` |

### Reglas

- **El nombre de la prueba dice qué comprueba:** `rechazaVentaCuandoElCreditoNoAlcanza()`, nunca `test1()`.
- **Estructura preparar, actuar, comprobar** (*Arrange, Act, Assert*), separadas por una línea en blanco.
- **Una regla del negocio, al menos una prueba.** Cada criterio de aceptación de la historia en
  Jira se convierte en una prueba.
- **Las pruebas no dependen del orden** ni de datos que dejó otra prueba.
- **Un error corregido lleva una prueba** que lo reproduce, para que no vuelva.

---

## 10. Seguridad

- **Nunca subas credenciales**: contraseñas, tokens, `.env`, `local.properties`. Todo va por
  variables de entorno, con un archivo `.example` de referencia.
- **Contraseñas con BCrypt**, nunca en texto plano ni con MD5 o SHA sin sal.
- **Validar siempre en la API**, aunque el panel o la app ya hayan validado. El cliente puede fallar
  o ser modificado; la API es la última defensa.
- **Consultas parametrizadas siempre.** Nunca armar SQL concatenando texto del usuario.
- **Ningún endpoint de negocio sin control de rol** (GRIFO-19).
- **No registrar datos sensibles** en los logs: contraseñas, tokens, documentos de clientes.
- **Solo HTTPS en despliegue** (GRIFO-72). HTTP únicamente en local.

---

## 11. Definición de terminado

Una historia está **terminada** cuando cumple **todo** esto. Si falta algo, sigue en curso.

- [ ] Cumple los criterios de aceptación de la historia en Jira
- [ ] Probada en local: las pruebas pasan y la funcionalidad se vio funcionando
- [ ] Tiene pruebas nuevas para las reglas que agrega
- [ ] Sigue este estándar
- [ ] El README de la carpeta está al día si cambió cómo se levanta o se usa
- [ ] El PR fue revisado y aprobado por alguien que no es el autor
- [ ] El CI está en verde
- [ ] Está fusionado en `develop`
- [ ] La historia se movió en Jira

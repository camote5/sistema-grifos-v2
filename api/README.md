# api/ — API REST

Responsable: **Manuel Vega** (Backend y API)

Núcleo de negocio del sistema. Las tres aplicaciones consumen esta API.

- Java 21 · Spring Boot 4.1.1 · Maven
- Web MVC, Data JPA, Validation, Actuator, Flyway y el driver de PostgreSQL

## Levantar la API

Primero la base de datos, que vive en `datos/`:

```bash
cd ../datos && docker compose up -d
```

Después la API:

```bash
./mvnw spring-boot:run          # http://localhost:8080
```

## Comprobar que está viva

| Endpoint | Qué devuelve |
|---|---|
| `GET /api/salud` | Estado, versión de PostgreSQL y cuántas tablas ve |
| `GET /actuator/health` | Salud del servicio con el detalle de la conexión a la base |

```bash
curl -s localhost:8080/api/salud
```

## Base de datos

**Este proyecto no define el modelo**: lo hace `datos/migraciones/` (GRIFO-12), que es la
fuente única. Maven copia esos scripts a `db/migration` al compilar y Flyway los aplica al
arrancar, así que el jar viaja con las migraciones dentro. Hibernate está en `ddl-auto=none`:
nadie crea tablas desde el código.

Para apuntar a otra base, sin tocar el código:

```bash
GRIFO_DB_URL=jdbc:postgresql://host:5432/grifo GRIFO_DB_USER=usuario GRIFO_DB_PASSWORD=clave ./mvnw spring-boot:run
```

## Seguridad

Todavía no hay autenticación: llega en GRIFO-18 (token) y GRIFO-19 (control por rol). Hasta
entonces, cualquier endpoint que se agregue queda abierto, así que **ningún endpoint de negocio
debería fusionarse antes que esas dos historias**.

Al desplegar (GRIFO-72), dos cosas que en local se dejan abiertas a propósito:

```bash
MANAGEMENT_ENDPOINT_HEALTH_SHOW_DETAILS=when-authorized   # deja de mostrar el detalle de la base
GRIFO_DB_PASSWORD=...                                     # nunca la contraseña de desarrollo
```

## Pruebas

```bash
./mvnw verify
```

Necesitan la base levantada: comprueban que el contexto arranca y que el modelo de GRIFO-12
está aplicado (28 tablas y los 3 roles). En CI, GitHub Actions levanta un PostgreSQL 17 para esto.

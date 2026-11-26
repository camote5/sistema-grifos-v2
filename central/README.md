# ms-central

Servicio del **centro** de GRIFO v2: lo que es de toda la empresa y no de una sede. Spring Boot 4.2, Java 25,
PostgreSQL 17 (base propia `grifo_central`), puerto `8083`. Diseño:
[`../docs/superpowers/specs/2026-11-26-reestructuracion-en-celdas-design.md`](../docs/superpowers/specs/2026-11-26-reestructuracion-en-celdas-design.md);
cómo se integra con cada sede: [`../docs/v2/backend.md`](../docs/v2/backend.md), sección 4.20.

```
App del dueño ──► ms-central ◄── latido cada 30 s ── celda E01 (API + base de la sede)
   (token DUENO)      │        ◄── latido cada 30 s ── celda E02
                      └─ órdenes (bloquear, desbloquear) en la respuesta al latido
```

## Qué hace

- **Cuenta e ingreso del dueño.** Es el único que firma sus tokens (RS256, emisor `grifo-central`, rol `DUENO`) y
  publica la llave en `/api/v1/auth/jwks`. Las celdas y `ms-precios` los verifican con esa llave. Ninguna sede guarda
  la contraseña del dueño. Cinco ingresos fallidos seguidos hacen esperar 15 minutos. El usuario tiene 33 caracteres
  como mucho (cada sede le crea una cuenta espejo `usuario@centro`) y la contraseña, entre 8 y 72.
- **Registro de sedes.** Código, nombre, dirección, anexo SUNAT, URL pública y **número de serie** de comprobantes
  (`F00n`, `B00n`, `FC0n`, `BC0n`): lo reparte el centro para que dos sedes no coincidan.
- **Clave de cada celda.** Se genera al registrar la sede y se muestra **una sola vez**; aquí se guarda su SHA-256.
  Renovarla invalida la anterior en el acto.
- **Latido.** Cada celda informa cada 30 s su versión, su última venta, si está bloqueada y qué serie usa. Con eso el
  dueño ve qué sedes están en línea y sus alertas.
- **Órdenes.** El dueño bloquea o desbloquea una sede; la orden viaja en la respuesta al siguiente latido y se cierra
  cuando la celda confirma. **El centro nunca llama a una celda**: siempre empieza la celda.

## Endpoints

Todos bajo `/api/v1`. Errores en RFC 9457.

| Quién | Endpoint | Qué hace |
|---|---|---|
| Público | `POST /auth/login` `{username, password}` | `{token, expiraEn, usuario}` |
| Público | `GET /auth/jwks` | Llave pública de firma |
| Dueño | `GET /auth/yo`, `POST /auth/renovar`, `POST /auth/clave` `{actual, nueva}` | Su sesión |
| Dueño | `GET /sedes`, `GET /sedes/{codigo}` | Sedes con su estado (`enLinea`, `ultimoLatido`, `alertas`, …) |
| Dueño | `POST /sedes` `{codigo, nombre, direccion?, anexo?, numeroSerie?, urlPublica?}` | Registra; responde `{sede, clave}` |
| Dueño | `PUT /sedes/{codigo}` | Corrige nombre, dirección, anexo, URL o la da de baja (`activa`); lo que no se envía no cambia. Una sede de baja no late ni recibe órdenes |
| Dueño | `POST /sedes/{codigo}/clave` | Renueva la clave de la celda |
| Dueño | `POST /sedes/{codigo}/bloqueo` `{bloquear, motivo}` | Deja la orden; bloquear exige motivo |
| Dueño | `GET /sedes/{codigo}/ordenes` | Las últimas 50 órdenes y su estado |
| Celda | `POST /celdas/latido` (cabeceras `X-Grifo-Celda`, `X-Grifo-Celda-Clave`) | Informa y recibe órdenes |

**Alertas de una sede:** `SIN_CONEXION` (sin latido en 90 s), `SERIE_DISTINTA` (la celda usa otro número de serie que el
asignado) y `BLOQUEO_SIN_APLICAR` (la sede no está como el dueño la dejó).

**Contrato del latido (versión 1).** Envía `{version, versionApi, ultimaVentaEn, pendientesDeEnvio` (lo llena la
fase 4)`, bloqueada,
numeroSerie, confirmaciones:[{orden, resultado}]}` y recibe `{version, sede:{codigo, numeroSerie, bloqueada},
ordenes:[{id, tipo, motivo, creadaPor}]}`. Solo crece: los campos desconocidos se ignoran en los dos lados.

## Ejecutar y probar

```bash
createdb -h localhost -p 5433 -U grifo grifo_central      # una vez, en el Postgres de datos/docker-compose.yml
GRIFO_CENTRAL_DUENO_USERNAME=dueno GRIFO_CENTRAL_DUENO_PASSWORD=<8 o más> ./mvnw spring-boot:run

# pruebas: contra una base temporal y vacía, nunca la de desarrollo
GRIFO_CENTRAL_DB_URL=jdbc:postgresql://localhost:5434/grifo_central_pruebas ./mvnw test
```

Variables: [`.env.example`](.env.example). Una celda se conecta con `GRIFO_CENTRAL_URL` y `GRIFO_CELDA_CLAVE`
(sección 4.20 del backend).

## Reglas

- Escribe solo en `grifo_central`. No lee ni escribe la base de ninguna sede ni la de `ms-precios`.
- Migraciones nuevas en `src/main/resources/db/migration/`; nunca se edita una existente.
- El contrato del latido solo crece; lo que se quita, una versión después.

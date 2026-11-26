# AGENTS.md — api/ (Spring Boot)

Reglas comunes en [`../AGENTS.md`](../AGENTS.md). Detalle en la sección 5 de
[`../docs/estandar-codigo.md`](../docs/estandar-codigo.md).

**Dueño:** Manuel Vega · Java 25 · Spring Boot 4.2 · Maven · paquete `pe.edu.tecsup.grifo`

## Estructura

Por funcionalidad, no por capa: `despacho/` contiene `DespachoController`, `DespachoService`,
`DespachoRepository`, la entidad `Despacho` y `dto/`. Lo compartido va en `comun/`.

## Reglas

- Controller delgado: valida con `@Valid` y delega. Reglas y `@Transactional` en el Service.
- Inyección por constructor. Nunca `@Autowired` sobre atributos.
- DTOs como `record`. Nunca devuelvas una entidad JPA en un endpoint.
- `BigDecimal` para dinero y galones; `OffsetDateTime` para fechas.
- Rutas `/api/v1/<recurso-en-plural>`; errores con `ProblemDetail` (RFC 9457) desde un
  `@RestControllerAdvice` en `comun/`.
- Reutiliza lo de `comun/` en vez de crear tus propias excepciones: `RecursoNoEncontradoException`
  (404), `DatoDuplicadoException` (409) y `ReglaDeNegocioException` (422). `ManejadorDeErrores`
  ya las convierte a RFC 9457. Excepción justificada: `OperacionBloqueadaException` (409 «Operación bloqueada»)
  para lo que otro servicio posee (hoy, el cambio manual de precio con ms-precios); `DatoDuplicadoException`
  daría el título engañoso «Dato duplicado».
- Fechas con `comun/Fechas`: `Fechas.ahora()` para registrar y `Fechas.enPeru(...)` para
  responder. Todas las fechas de la API salen en hora de Perú.
- El usuario que hace la petición sale del claim `uid` del token (`@AuthenticationPrincipal Jwt`).
- `ddl-auto=none`: las tablas las crea Flyway desde `../datos/migraciones/`. No agregues
  migraciones aquí.
- Logger, nunca `System.out.println`.
- **Todo endpoint de negocio va bajo un prefijo de la matriz de permisos** de
  `comun/SeguridadConfig.java` (tabla en `README.md`). Si creas un recurso nuevo, agrégalo a la
  matriz y a `PermisosPorRolTest` en el mismo PR.

## Probar

```bash
cd ../datos && docker compose up -d
cd ../api && ./mvnw verify                      # las pruebas necesitan la base
./mvnw spring-boot:run && curl -s localhost:8080/api/salud
```

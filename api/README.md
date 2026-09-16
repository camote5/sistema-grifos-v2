# api/ — API REST (Spring Boot)

Responsable: **Manuel Vega** (Backend y API)

Java 21 (Temurin) · Spring Boot · Maven · PostgreSQL

## Levantarlo

```bash
cd api
./mvnw spring-boot:run     # http://localhost:8080
```

La base de datos se levanta con Docker desde `datos/`. Ver `datos/README.md`.

## Estructura

```
src/main/java/pe/tecsup/grifo/
  config/       Configuración y seguridad
  domain/       Entidades JPA
  repository/   Acceso a datos
  service/      Lógica de negocio
  web/          Controladores REST
```

> Pendiente: el proyecto base se crea en **GRIFO-13**.

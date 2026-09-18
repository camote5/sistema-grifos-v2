# datos/ — Modelo, migraciones y datos de prueba

Responsable: **Anders Diaz** (Datos e integraciones)

Esta carpeta es la **única fuente de verdad del modelo de datos**. Las tres aplicaciones
se basan en lo que está aquí; nadie define entidades por su cuenta.

| Archivo | Contenido |
|---|---|
| `modelo-er.md` | Diagrama entidad-relación (GRIFO-12) |
| `migraciones/` | Scripts SQL versionados |
| `semillas/` | Datos de prueba compartidos por el equipo |

## Base de datos local

```bash
docker compose up -d      # PostgreSQL en el puerto 5432
```

El modelo ER está en [`modelo-er.md`](modelo-er.md) y el script que crea las tablas en
[`migraciones/V1__modelo_inicial.sql`](migraciones/V1__modelo_inicial.sql).

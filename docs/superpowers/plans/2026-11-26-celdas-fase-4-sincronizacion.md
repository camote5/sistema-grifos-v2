# Celdas, fase 4: sincronización de las sedes con el centro

**Fecha:** 26/11/26

**Objetivo:** el centro tiene una copia de las ventas, cajas, comprobantes y stock de todas las sedes, que se pone al
día sola después de un corte.
**Arquitectura:** bandeja de salida en la celda llenada por disparadores (misma transacción que el hecho); envío por
lotes del estado actual de cada fila; recepción idempotente en `ms-central`, esquema `consolidado`.
**Stack:** Spring Boot 4.2, Java 25, PostgreSQL 17, Flyway.
**Spec:** `docs/superpowers/specs/2026-11-26-reestructuracion-en-celdas-design.md` (fila 4 del plan de fases).

## Global Constraints (Restricciones globales)

- Migraciones nuevas; nunca editar una existente. Cada servicio escribe solo en su base.
- Vender nunca espera al envío ni falla por él.
- De la sede solo sale lo que ya exponen las vistas del esquema `analitica` (nada sensible).
- La sede de cada fila la decide la clave de la celda, nunca el contenido.
- El contrato lleva versión y solo crece; ambos lados toleran tablas y columnas desconocidas.
- Una instalación sin centro no acumula eventos.

## Review Focus (Foco de revisión)

- Inyección por nombres de tabla o columna (van a SQL): solo listas cerradas.
- Una celda escribiendo o borrando filas de otra sede.
- Pérdida de eventos: transacciones que confirman en desorden, fallas entre «enviar» y «marcar enviado».
- Disparadores: costo por venta, tablas que cambian mucho sin que cambie lo que se envía.
- Lotes malformados: que no dejen el consolidado a medias.

### Task 1 (Tarea 1): recepción y modelo consolidado en ms-central

- [x] `EventosDeCeldaTest`; `V2__modelo_consolidado.sql`, `consolidado/Consolidado`, `POST /celdas/eventos`,
  `GET /sedes/{codigo}/sincronizacion`, alerta `SINCRONIZACION_ATRASADA`.

### Task 2 (Tarea 2): bandeja de salida en la celda

- [x] `BandejaDeSalidaTest`; `V31__bandeja_de_salida_al_centro.sql` (disparadores, vista `analitica.tanque`),
  `BandejaDeSalida`.

### Task 3 (Tarea 3): envío por lotes

- [x] `EnvioAlCentro`, `ClienteCentral.enviar`; reintento con espera creciente; carga inicial; purga.

### Task 4 (Tarea 4): latido con pendientes y órdenes recordadas en la base

- [x] `LatidoDeCeldaTest` (dos pruebas nuevas); tabla `orden_del_centro`.

### Task 5 (Tarea 5): documentación

- [x] `docs/v2/backend.md` 4.21, `central/README.md`, `.env.example`.

### Task 6 (Tarea 6): demo (fuera del repositorio)

- [ ] Verificar la carga inicial de E01 y E02, una venta nueva en el consolidado y la puesta al día tras detener el centro.

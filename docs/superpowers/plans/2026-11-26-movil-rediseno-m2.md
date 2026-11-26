# App Android del dueño, rediseño M2 — Estadísticas de ventas por período — Implementation Plan

**Fecha:** 26/11/26

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Objetivo:** que el dueño vea en su app las ventas por período (hoy, semana, mes) con cifras y gráficos: por día y
sede, por combustible, por medio de pago y por tipo de comprobante, comparadas con el período anterior.

**Arquitectura:** la pestaña Ventas pasa de «Ventas de hoy» a estadísticas con selector de período. Los totales
salen de los reportes que la API ya tiene (`/reportes/diario|semanal|mensual`); la serie por día y sede sale de un
endpoint nuevo y pequeño (`/reportes/serie`), porque pedir un reporte por cada día serían hasta 31 consultas. La app
no calcula montos.

**Stack:** el de la M1 (`docs/superpowers/plans/2026-11-26-movil-rediseno-m1.md`); en la API, Spring Boot 4.2 y
Java 25.

**Diseño:** prototipo `docs/v2/prototipo/movil/Estadisticas.dc.html` e `Inicio.dc.html` («Ventas de la semana»).
Decisión del controlador: los períodos son los que la API sabe comparar —Hoy, Semana y Mes, con ‹ › para ir al
anterior y al siguiente— en lugar de «14 días» y «Rango» del prototipo.

## Global Constraints (Restricciones globales)

- Todas las de la M1. Rama `movil/v2-rediseno-m2` desde `develop` (`6b574f2`). Sin push ni PR. Commits `V2: …` con
  `Co-Authored-By: Claude Fable 5.2 <noreply@anthropic.com>`.
- Se toca `movil/`, `docs/` y, solo en la Tarea 0, `api/` (más los tipos generados del front si cambia el OpenAPI).
- **La app no calcula montos:** totales, variaciones y ticket promedio vienen de la API. Los anchos y alturas de los
  gráficos son proporciones de dibujo.
- Volúmenes por unidad (gal y m³ no se suman): usar `volumenes` donde exista.
- Fechas y semanas en `America/Lima`; la semana va de lunes a domingo (como la API).
- Gráficos con `Canvas`, con descripción accesible que diga sus cifras; series que se distinguen por trazo además del
  color (línea continua y punteada).
- Al cerrar cada tarea: en `movil/`, `./gradlew assembleDebug testDebugUnitTest`; en la Tarea 0, la suite de la API.

## Review Focus (Foco de revisión)

1. Período sin ventas (semana futura, sede nueva) → «Sin ventas en este período», sin gráficos vacíos ni divisiones
   por cero; la comparación nula no muestra flecha. Tareas 0 y 2.
2. Cambiar rápido de período o de sede → se ve solo la respuesta del último pedido, nunca datos de un período con el
   rótulo de otro. Tarea 2.
3. Un rango enorme o mal formado en `/reportes/serie` → 422 con mensaje; nunca una consulta de años. Tarea 0.
4. Semana que cruza de mes o de año, y el primer día del mes → los rótulos y los límites del período coinciden con
   los de la API. Tareas 0 y 2.
5. Sin conexión al cambiar de período → conserva lo anterior marcado como no actualizado y ofrece «Reintentar».
   Tarea 2.

---

### Task 0 (Tarea 0): API — serie de ventas por día y ticket promedio

**Files:** Modify `api/.../reporte/{ReporteController.java,ReporteService.java,dto/Reporte.java}`,
`docs/v2/backend.md` (4.7 y tabla de endpoints); Create `reporte/dto/SerieDeVentas.java`; Test
`reporte/SerieDeVentasTest.java` y el de reportes existente; regenerar `front/compartido/api/esquema.d.ts`.

**Interfaces (Produces):**
- `GET /api/v1/reportes/serie?desde=AAAA-MM-DD&hasta=AAAA-MM-DD[&estacionId=]` (los mismos roles que
  `/reportes/**`): `List<PuntoDeSerie(LocalDate fecha, Short estacionId, String estacionCodigo, long ventas,
  BigDecimal total, List<Volumen> volumenes)>`, una fila por día y estación **con ventas** (los días sin ventas no
  vienen), ordenada por fecha y estación, sin contar anuladas, con el día en hora de Lima. `desde` y `hasta`
  obligatorios, `desde <= hasta` y como máximo 92 días: si no, 422 con mensaje.
- `Reporte.Ventas` suma `ticketPromedio` (`total / cantidad`, 2 decimales `HALF_UP`; `null` si no hubo ventas).
  Campo aditivo: la IA y el panel no cambian.

- [ ] Prueba que falla: dos estaciones y tres días → filas correctas; una venta anulada no cuenta; una venta a las
  23:30 de Lima cae en su día; rango de 93 días, `desde > hasta` o fecha mal formada → 422; `estacionId` filtra;
  DUENO sí, OPERADOR no. `ticketPromedio` con y sin ventas.
- [ ] Una sola consulta agrupada (sin N+1). `EsquemasUnicosTest` y `PermisosPorRolTest` en verde.
- [ ] Commit `V2: serie de ventas por dia y ticket promedio en los reportes`.

### Task 1 (Tarea 1): datos de reportes en la app

**Files:** Create `datos/remoto/ReportesApi.kt`, `datos/remoto/dto/ReporteDto.kt`, `datos/ReportesRepository.kt`;
Modify `di/Contenedor.kt`; Test `datos/ReportesRepositoryTest.kt`.

**Interfaces (Produces):** `ReportesRepository.reporte(periodo: PeriodoDeVentas, estacionId: Int?)` y
`serie(desde, hasta, estacionId?)`; `PeriodoDeVentas` = `Dia(fecha)`, `Semana(año, número ISO)`, `Mes(año, mes)` con
`anterior()`, `siguiente()`, `rotulo()` («Hoy», «Semana del 23 al 29 de nov», «Noviembre 2026»), `desde()`,
`hasta()` y `esFuturo(hoy)`; el parámetro de cada endpoint (`fecha`, `semana=2026-W48`, `mes=2026-11`).

- [ ] Prueba que falla: parámetros exactos de cada período; semana que cruza de año (2026-W53 / 2027-W01); rótulos;
  no deja pasar al futuro.
- [ ] Commit `V2: reportes y serie de ventas en la capa de datos de la app`.

### Task 2 (Tarea 2): Ventas por período

**Files:** Modify `ui/ventas/{VentasScreen.kt,VentasViewModel.kt,VentasUiState.kt}`; Create
`ui/componentes/GraficoDeLineas.kt`; Test `VentasViewModelTest.kt`.

- [ ] Cabecera «Estadísticas de ventas» con selector Hoy | Semana | Mes, ‹ › y el rótulo del período; selector de
  sede (Todas, E01, E02…). El período y la sede se conservan al girar y al volver.
- [ ] Totales: ventas en S/ con ▲ ▼ frente al período anterior (`comparacion.variacionTotal`), volumen por unidad
  con su variación, comprobantes (`cantidad`, y anuladas si hay) y ticket promedio.
- [ ] «Ventas por día»: `GraficoDeLineas` con una serie por sede (continua y punteada, leyenda con nombre), eje con
  el primer y último día y el máximo; en «Hoy» se muestra lo que ya había (barras por sede del resumen en vivo).
  Mejor día del período, tomado de la serie.
- [ ] «Por combustible»: barras con importe y volumen de `combustible.porProducto`; «Por medio de pago» y «Por
  comprobante»: barra apilada con leyenda y montos.
- [ ] Estados: cargando, sin ventas, error con «Reintentar», y datos anteriores marcados si falla la actualización.
- [ ] Prueba que falla: los cinco puntos del Review Focus que tocan esta tarea; el período futuro deshabilita ›.
- [ ] Commit `V2: estadisticas de ventas por periodo en la app del dueno`.

### Task 3 (Tarea 3): Inicio con las ventas de la semana y cierre

**Files:** Modify `ui/inicio/*`; `movil/AGENTS.md`, `docs/v2/movil.md`; Test `InicioViewModelTest.kt`.

- [ ] Tarjeta «Ventas de la semana» (prototipo): barras de los últimos 7 días de la sede elegida (o todas), la de
  hoy resaltada con su monto, y «Ver más» → Ventas. Se pide una vez al entrar y al deslizar; si falla, la tarjeta no
  se dibuja (el resto de Inicio sí).
- [ ] Prueba que falla: suma por día cuando es «Todas» hecha con las filas de la API (proporción de dibujo y el monto
  de cada día tal como lo entrega la API por sede: con «Todas» el monto del día es el de la consulta sin
  `estacionId`); sin datos no hay tarjeta.
- [ ] Commit `V2: ventas de la semana en el inicio de la app`.

## Cobertura

| Prototipo | Tarea |
|---|---|
| Estadísticas: período, totales, por día y sede, por combustible, por medio de pago | 0, 1, 2 |
| Inicio: «Ventas de la semana» | 3 |
| «Precio y volumen» (efecto de una subida en el volumen) | No entra: necesita cruzar precios y ventas; se evalúa en la M4 |

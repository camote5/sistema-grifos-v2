# Casos de prueba — Inventario: stock y mermas (GRIFO-29)

Historia: **GRIFO-29 · Pruebas del módulo de inventario**. Verifica los cálculos de GRIFO-25
(recepciones), GRIFO-26 (stock por tanque) y GRIFO-27 (mermas) con distintos escenarios.

Criterio de Jira: *"Verificar los cálculos de stock y mermas con distintos escenarios."* Se
desglosa en:

1. **Stock:** recepciones − despachos de todas las mangueras del tanque, y su nivel de alerta.
2. **Merma:** teórico − medido, en galones y en porcentaje, para el periodo entre mediciones.
3. **Casos borde:** sin mediciones, teórico cero o negativo, redondeo, corte por fecha.

## Fórmulas que se verifican

```
stock    = Σ recepciones − Σ despachos (de todas las mangueras del tanque)
teórico  = medición anterior + recepciones del periodo − despachos del periodo
merma    = teórico − medido          (positiva: falta; negativa: sobra)
%        = merma / teórico × 100     (2 decimales, HALF_UP; null si teórico ≤ 0)
nivel    = CRITICO si stock ≤ crítico · BAJO si stock ≤ mínimo · NORMAL en otro caso
```

## Técnicas usadas

| Técnica | Dónde |
|---|---|
| **Tabla de escenarios** (`@CsvSource`) | 8 escenarios de merma con dos mediciones (`MermaServiceTest`) |
| **Valores límite** | Nivel: 999.999 / 1000 / 1000.001 / 2000 / 2000.001 · espacio libre: 1500 / 1500.001 · redondeo: 0.005 % → 0.01 y 0.0049 % → 0.00 · corte a las 23:59:59.999999 |
| **Prueba de escenario de punta a punta** | Una jornada con dos tanques, por HTTP y contra la base (`JornadaInventarioTest`) |
| **Dobles de prueba (Mockito)** | `MermaService` con el stock y las mediciones simulados: cada escenario fija lo recibido, lo despachado y lo medido |

## Casos

| ID | Criterio | Caso | Esperado | Tipo · archivo |
|---|---|---|---|---|
| INV-01 | 1 | Tanque sin movimientos | Stock 0, nivel CRITICO, espacio libre = capacidad | Integración · `api/…/inventario/StockControllerTest` |
| INV-02 | 1 | Dos recepciones y despachos por dos mangueras, más otro tanque | Solo cuentan las mangueras del tanque | Integración · `StockControllerTest` |
| INV-03 | 1 | Stock en un instante: antes, justo en y después de la recepción | 0 / 4000 / 3500 | Integración · `StockControllerTest` |
| INV-04 | 1 | Valores límite del nivel | 999.999 y 1000 CRITICO · 1000.001 y 2000 BAJO · 2000.001 NORMAL | Integración · `StockControllerTest` |
| INV-05 | 1 | Recepción que supera el espacio libre por 0.001 gal | 422 con el espacio libre en el mensaje | Integración · `StockControllerTest` |
| INV-06 | 2 | Escenario sin pérdida | Merma 0, 0.00 % | Unitaria · `api/…/inventario/MermaServiceTest` |
| INV-07 | 2 | Faltante normal (20 gal de 5 500) | 0.36 % | Unitaria · `MermaServiceTest` |
| INV-08 | 2 | Sobrante (10 gal) | Merma −10, −0.18 % | Unitaria · `MermaServiceTest` |
| INV-09 | 2 | Sin movimientos en el periodo | Merma = medición anterior − medida | Unitaria · `MermaServiceTest` |
| INV-10 | 2 | Solo despachos / recepción durante el turno | Entradas y salidas son solo las del periodo | Unitaria · `MermaServiceTest` |
| INV-11 | 2 | Una sola medición | El periodo empieza en 0 | Unitaria · `MermaServiceTest` |
| INV-12 | 3 | Redondeo en el borde | 0.005 % → 0.01 · 0.0049 % → 0.00 | Unitaria · `MermaServiceTest` |
| INV-13 | 3 | Sin mediciones | `calculada: false`, "No hay datos suficientes" | Unitaria · `MermaServiceTest` · Integración · `MermaControllerTest` |
| INV-14 | 3 | Teórico 0 o negativo | Merma calculada, % null | Unitaria · `MermaServiceTest` |
| INV-15 | 3 | Corte por fecha | Último microsegundo del día en hora de Perú | Unitaria · `MermaServiceTest` |
| INV-16 | 3 | Mediciones a las 23:59:59 y a las 00:00 del día siguiente | Cada fecha toma la suya | Integración · `MermaControllerTest` |
| INV-17 | 1 y 2 | **Jornada completa:** 2 tanques, 2 recepciones, 5 despachos, 4 mediciones | G90 cuadra exacto; DB5 pasa por BAJO y CRITICO y cierra con 12.5 gal de faltante (1.25 %); la tercera cisterna no entra | Escenario · `api/…/inventario/JornadaInventarioTest` |
| INV-18 | 3 | La merma de un día ignora la medición del día siguiente | 5 gal, no la del 15/10 | Escenario · `JornadaInventarioTest` |
| INV-19 | 2 | Medición: valores límite −0.001 / 0 / capacidad / capacidad + 0.001 | 400 / 201 / 201 / 422 | Integración · `MermaControllerTest` |

## Cómo correrlas

```bash
cd api && ./mvnw test -Dtest='MermaServiceTest'                                        # unitarias, sin base
cd api && ./mvnw test -Dtest='StockControllerTest,MermaControllerTest,JornadaInventarioTest'  # con la base
```

## Errores encontrados

Ninguno en los cálculos. Hallazgo de diseño (no es un error): si se registran despachos sin la
recepción que los abastece, el teórico queda negativo; la merma se calcula igual, pero sin
porcentaje (INV-14). Conviene que el panel lo marque como dato a revisar.

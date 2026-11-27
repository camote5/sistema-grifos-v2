# Prueba local de la predicción de quiebre de stock

**Fecha:** 27/11/26 · **Datos:** historial **SIMULADO** de 180 días (`datos/semillas/historial_simulado.py`, semilla 2711)

Todo en local, sin tocar la demo: base temporal nueva con las 32 migraciones, una sede de prueba (E09) con 2 islas, 3
tanques, 4 mangueras y 3 operadores, y `datos/semillas/pruebas/probar_en_base.sh 180`.

## El historial

23 027 ventas en 180 días, 541 cajas, 72 recepciones de cisterna y 540 mediciones. La auditoría de cuadre (las mismas
consultas de `test-rendimiento/auditoria.sh` más las propias del historial) dio **todo en cero**: sin `uuid` ni
comprobantes repetidos, series sin huecos, pagos y detalle que suman el total, gravada + IGV = total, ninguna venta con
un precio fuera de su tramo ni fuera del horario de su caja, cajas cuadradas, ningún tanque negativo ni sobre su
capacidad. Aplicarlo tardó 5 s; volver a correrlo sobre la misma sede se niega.

## El pronóstico (analítica)

Consumo de los próximos 30 días, medido sobre los últimos 28 días que el modelo no vio:

| Tanque | Error del árbol | Error del promedio | Método elegido | Error elegido | Consumo medio esperado |
|---|---|---|---|---|---|
| T-DIE (Diésel) | 52.89 gal/día | 78.74 gal/día | árboles de decisión | 12.40 % | 399.87 gal/día |
| T-GLP (GLP) | 52.08 gal/día | 70.98 gal/día | árboles de decisión | 13.26 % | 401.66 gal/día |
| T-REG (Regular) | 82.01 gal/día | 75.94 gal/día | **promedio** | 14.65 % | 516.55 gal/día |

En el Regular el promedio simple se equivocó menos que el árbol, así que se usa el promedio: la regla «un modelo que no
le gana al promedio no se usa» funcionó. Los tres pronósticos tardaron 0.79 s.

## La respuesta del asistente

Con el stock de cada tanque (recepciones − despachos) y su mínimo:

> Pronóstico (una estimación, no una certeza): T-DIE (Diésel B5 S-50) llega a su nivel mínimo mañana, el 28/11 (consume
> unos 399.87 gal por día; árboles de decisión; en los últimos 28 días se equivocó en 52.89 gal por día (12.40 %)).
> T-GLP (GLP vehicular) llega a su nivel mínimo en 2 días, el 29/11 (…). T-REG (Gasohol Regular) llega a su nivel mínimo
> en 4 días, el 01/12 (…).

Con un solo tanque redacta el modelo local (`qwen3.5:9b`), que eligió bien la consulta y cuyas cifras pasaron la
verificación:

> El Gasohol Regular en el tanque T-REG llegará a su nivel mínimo de 1,500.00 gal aproximadamente en 4 días, con fecha estimada para el 01/12. Este cálculo es una estimación basada en un consumo diario promedio de 516.55 gal y considera que en los últimos 28 días hubo un error medido de 75.94 gal por día (14.65 %). El horizonte de proyección para esta situación es de 30 días.

Comprobación a mano del Regular: stock 3 874.80 gal, mínimo 1 500 gal, margen 2 374.80 gal a unos 516.55 gal por día →
toca el mínimo durante el quinto día, el 01/12 (hoy es el día 0).

## Lo que esta prueba no cubre

- La llamada HTTP del asistente a la analítica con un token real: aquí el asistente recibió la misma respuesta que da la
  analítica, por un transporte simulado (el camino HTTP está cubierto por las pruebas unitarias de cada servicio).
- La API de Spring: el stock se calculó con la misma fórmula de `StockService` directamente en la base.
- Datos reales: el patrón es el que fabrica el generador; con datos reales los errores pueden ser otros.

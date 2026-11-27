# Evaluación del asistente: deepseek-flash

**Fecha:** 27/11/26 15:11 · **Casos:** 70

> **Nota:** corrida contra la API directa de DeepSeek (`https://api.deepseek.com`, modelo `deepseek-flash`, DeepSeek-V4.1-Flash), sin pausas. DeepSeek responde 400 al formato `json_schema`; desde esta corrida el asistente lo recuerda y pide `json_object` de entrada, así que solo falló la primera llamada (antes fallaba una por pregunta y la mediana era de 1.58 s). Tokens que reportó el proveedor en las 83 llamadas: 91 336 de entrada (74 624 desde caché) y 9 312 de salida (5 456 de razonamiento); costo, cerca de un centavo de dólar.

## Elegir la consulta

| Medida | Resultado |
|---|---|
| Consulta correcta | 70 de 70 (100.0 %) |
| Consulta y periodo correctos | 69 de 70 (98.6 %) |
| Decididas por palabras clave (el modelo no respondió algo válido) | 0 de 70 (0.0 %) |
| Tiempo por pregunta | mediana 1.13 s · máximo 2.82 s |

### Por consulta

| Consulta | Aciertos |
|---|---|
| `anomalias` | 4 de 4 |
| `asistencia` | 4 de 4 |
| `envios_sunat` | 5 de 5 |
| `equipamiento` | 8 de 8 |
| `fuera_de_alcance` | 7 de 7 |
| `horario` | 4 de 4 |
| `merma` | 6 de 6 |
| `precios` | 5 de 5 |
| `quiebre_de_stock` | 6 de 6 |
| `sesiones_operador` | 4 de 4 |
| `tanques` | 5 de 5 |
| `ventas` | 8 de 8 |
| `ventas_operador` | 4 de 4 |

### Fallos

Ninguno.

## Redactar

| Medida | Resultado |
|---|---|
| Redacciones descartadas por cifras sin respaldo | 0 de 13 (0.0 %) |
| Sin respuesta del modelo | 0 de 13 (0.0 %) |
| Tiempo por redacción | mediana 1.56 s · máximo 2.21 s |

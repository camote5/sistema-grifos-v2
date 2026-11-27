# Evaluación del asistente: deepseek-flash

**Fecha:** 27/11/26 14:59 · **Casos:** 70

> **Nota:** corrida contra la API directa de DeepSeek (`https://api.deepseek.com`, modelo `deepseek-flash`, DeepSeek-V4.1-Flash), sin pausas. DeepSeek responde 400 al formato `json_schema` y el asistente reintenta con `json_object`: los tiempos incluyen ese reintento. Tokens que reportó el proveedor en las 83 llamadas: 91 336 de entrada (71 168 desde caché) y 8 775 de salida (4 863 de razonamiento).

## Elegir la consulta

| Medida | Resultado |
|---|---|
| Consulta correcta | 70 de 70 (100.0 %) |
| Consulta y periodo correctos | 68 de 70 (97.1 %) |
| Decididas por palabras clave (el modelo no respondió algo válido) | 0 de 70 (0.0 %) |
| Tiempo por pregunta | mediana 1.58 s · máximo 3.75 s |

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
| Tiempo por redacción | mediana 1.30 s · máximo 1.94 s |

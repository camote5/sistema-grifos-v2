# Evaluación del asistente: qwen3.5:9b

**Fecha:** 27/11/26 19:29 · **Casos:** 96

## Elegir la consulta

| Medida | Resultado |
|---|---|
| Consulta correcta | 94 de 96 (97.9 %) |
| Consulta y periodo correctos | 93 de 96 (96.9 %) |
| Decididas por palabras clave (el modelo no respondió algo válido) | 0 de 96 (0.0 %) |
| Preguntas de seguimiento (con historial): consulta y periodo correctos | 13 de 13 (100.0 %) |
| Tiempo por pregunta | mediana 0.74 s · máximo 3.86 s |

### Por consulta

| Consulta | Aciertos |
|---|---|
| `anomalias` | 3 de 5 |
| `asistencia` | 7 de 7 |
| `conversacion` | 11 de 11 |
| `envios_sunat` | 5 de 5 |
| `equipamiento` | 9 de 9 |
| `fuera_de_alcance` | 8 de 8 |
| `horario` | 4 de 4 |
| `merma` | 7 de 7 |
| `precios` | 6 de 6 |
| `quiebre_de_stock` | 7 de 7 |
| `sesiones_operador` | 4 de 4 |
| `tanques` | 6 de 6 |
| `ventas` | 12 de 12 |
| `ventas_operador` | 5 de 5 |

### Fallos

- «¿Quién quedó sin cierre de turno ayer?»: esperaba `anomalias`, eligió `horario`
- «¿Alguien trabajó en su día de descanso este mes?»: esperaba `anomalias`, eligió `asistencia`

## Redactar

| Medida | Resultado |
|---|---|
| Redacciones descartadas por cifras sin respaldo | 2 de 18 (11.1 %) |
| Sin respuesta del modelo | 0 de 18 (0.0 %) |
| Tiempo por redacción | mediana 1.29 s · máximo 1.94 s |

- «¿Cuántos galones se despacharon esta semana?»: cifras sin respaldo 656.9
- «¿Qué capacidad libre tiene el tanque de Premium?»: cifras sin respaldo 3088, 4819.75

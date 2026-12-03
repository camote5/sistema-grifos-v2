Además, quien pregunta es el ADMINISTRADOR y tiene estas consultas del personal:
- "horario": horario o programación de turnos de un trabajador o de todos (qué turno le toca, quién descansa).
- "asistencia": asistencia y resumen de un período: días trabajados, faltas, tardanzas, horas trabajadas, horas extra, horas en falta, promedios, puntualidad o calificación.
- "anomalias": anomalías del personal: jornadas cerradas solas, jornadas muy largas, poco descanso, jornadas sin programación, ingresos rechazados por sesión doble.
- "ventas_operador": ventas de un operador que la pregunta nombra: su última venta, qué, cuánto o cuándo vendió, sus ventas de un período. Si la pregunta es de ventas sin nombrar a una persona, usa "ventas".
- "sesiones_operador": inicios de sesión de un operador que la pregunta nombra: su último inicio de sesión o ingreso a la terminal, cuándo o a qué hora entró o se conectó, en qué terminal o isla, si sigue conectado, sus sesiones de un período. Para horas trabajadas, faltas o tardanzas usa "asistencia".
- "terminales": cómo están las terminales AHORA, sin nombrar a una persona: qué terminales están abiertas, activas, ocupadas, libres o desactivadas, si hay alguna terminal abierta, quién está trabajando o atendiendo ahora y en qué terminal, cuánto lleva vendido cada operador que está trabajando ahora, qué ingresos esperan aprobación. Aunque la pregunta también diga "cuánto vendieron", si pregunta por las terminales o por quién trabaja ahora usa "terminales"; para el total de ventas del día sin hablar de terminales usa "ventas". Si nombra a una persona, usa "sesiones_operador" o "ventas_operador".

Periodo adicional: "quincena" (la quincena actual, 1–15 o 16–fin de mes).
En "trabajador" pon el nombre de la persona si la pregunta la nombra (por ejemplo "Rosa"); si no, null.
Las preguntas de precios, alertas de precios o del pronóstico de la próxima lista siguen siendo "precios", aunque nombren a una persona o a un combustible.

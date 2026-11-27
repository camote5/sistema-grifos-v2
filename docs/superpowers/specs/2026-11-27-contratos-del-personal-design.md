# Contratos del personal y su historial laboral

**Fecha:** 27/11/26 · **Pedido del usuario:** «agrega a la sección Personal desde cuándo fue empleado de la empresa para
mantener un registro y seguimiento de los días que trabajó y faltó desde el primer día hasta el término de su contrato;
también el tipo de contrato, por cuánto tiempo y la planilla».

## Decisiones (tomadas por el implementador; el usuario las revisa)

1. **Un trabajador tiene uno o más contratos sucesivos** (renovaciones), sin solaparse. Cada uno: tipo, cargo, fecha de
   inicio, fecha de fin (según el tipo) y una observación. Se registran, no se editan: un error se corrige terminando
   el contrato y registrando otro, y todo queda en el historial de cambios.
2. **Tipos de contrato** (legislación laboral peruana, D. Leg. 728 y modalidades formativas):

   | Tipo | Fecha de fin | Planilla |
   |---|---|---|
   | Plazo indeterminado | No lleva | En planilla |
   | Plazo fijo (sujeto a modalidad) | Obligatoria; los plazos fijos seguidos suman hasta 5 años (art. 74) | En planilla |
   | Tiempo parcial | Opcional | En planilla |
   | Locación de servicios | Obligatoria | No: recibo por honorarios |
   | Prácticas (modalidad formativa) | Obligatoria | No: convenio de prácticas |

   **La planilla se deduce del tipo**, no se elige: así nunca se contradicen.
3. **«Desde cuándo es empleado»** = su fecha de ingreso, que solo se adelanta si un contrato empieza antes (un contrato
   registrado hoy no borra los años que ya trabajó). Revisado tras la revisión independiente del 27/11/26.
4. **Seguimiento** (solo días con vínculo; los huecos entre contratos no cuentan y se muestran; uno mal registrado se
   anula y deja de contar): desde la fecha de ingreso hasta el fin del contrato vigente (o hasta hoy, lo que llegue antes), y
   también contrato por contrato: días como empleado, días programados, trabajados y faltados, tardanzas, minutos
   trabajados, extra y en falta, y la calificación. Se calcula con las mismas reglas del resumen por período (4.14),
   sin su límite de 93 días.
5. **Avisos:** un contrato que vence en 30 días o menos se marca «vence pronto»; uno vencido sin renovación, «vencido».
6. Lo registra el **administrador**; el dueño lo ve. No se guarda remuneración ni datos de pensión (no se pidió).

## Fuera de alcance

Cálculo de planilla (sueldos, CTS, gratificaciones), firma de contratos, documentos adjuntos.

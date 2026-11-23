import { Pastilla } from '@grifo/compartido/ui';
import type { Comprobante } from '../../consultas/useComprobantes';

type ConteosDelDiaProps = {
  /** Todos los comprobantes del día; `undefined` mientras carga o si falló. */
  dia: ReadonlyArray<Comprobante> | undefined;
};

const GRUPOS = [
  { nombre: 'Aceptados', tono: 'verde', estados: ['ACEPTADO', 'OBSERVADO'] },
  { nombre: 'Pendientes', tono: 'ambar', estados: ['PENDIENTE', 'ENVIADO'] },
  { nombre: 'Rechazados', tono: 'rojo', estados: ['RECHAZADO'] },
  { nombre: 'Anulados', tono: 'gris', estados: ['ANULADO'] },
] as const;

/** Cuatro conteos del día por estado en SUNAT; solo cuenta filas, no suma montos. */
export function ConteosDelDia({ dia }: ConteosDelDiaProps) {
  return (
    <section aria-label="Estado del día" className="comprobantes-dia" aria-busy={dia === undefined}>
      {GRUPOS.map((grupo) => (
        <div key={grupo.nombre} className="g-tarjeta comprobantes-dia__conteo">
          <Pastilla tono={grupo.tono}>{grupo.nombre}</Pastilla>
          <strong>{dia === undefined ? '–' : dia.filter((c) => c.estado !== undefined && grupo.estados.some((e) => e === c.estado)).length}</strong>
        </div>
      ))}
    </section>
  );
}

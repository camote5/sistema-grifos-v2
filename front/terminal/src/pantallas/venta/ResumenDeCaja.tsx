import { formatoSoles } from '@grifo/compartido/ui';
import type { components } from '@grifo/compartido/api';
import { MEDIOS, rotuloDeMedio } from './rotulos';

type ResumenDeCajaProps = { caja: components['schemas']['CajaResponse'] };

/** Primero los medios que la terminal conoce, en su orden; después, cualquier otro que mande la API. */
const ordenDeMedios = (medios: string[]) => [...Object.keys(MEDIOS).filter((m) => medios.includes(m)), ...medios.filter((m) => !(m in MEDIOS))];

/**
 * Resumen de caja (prototipo Main): cuántas ventas, el total y una fila por medio de pago. Todo sale de `resumen`
 * tal como lo manda la API: la terminal no suma nada.
 */
export function ResumenDeCaja({ caja }: ResumenDeCajaProps) {
  const resumen = caja.resumen;
  const ventas = resumen?.ventas ?? 0;
  const porMedio = resumen?.porMedioDePago ?? {};
  return (
    <section className="t-resumen" aria-labelledby="resumen-de-caja">
      <div className="t-resumen__cabeza">
        <h2 id="resumen-de-caja" className="t-resumen__titulo">Resumen de caja</h2>
        <span className="t-resumen__ventas">{ventas === 1 ? '1 venta' : `${ventas} ventas`}</span>
      </div>
      <strong className="t-resumen__total">{formatoSoles(String(resumen?.total ?? 0))}</strong>
      <dl className="t-resumen__medios">
        {ordenDeMedios(Object.keys(porMedio)).map((medio) => (
          <div key={medio}>
            <dt>{rotuloDeMedio(medio)}</dt>
            <dd>{formatoSoles(String(porMedio[medio] ?? 0))}</dd>
          </div>
        ))}
      </dl>
    </section>
  );
}

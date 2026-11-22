import { Monto } from '@grifo/compartido/ui';
import type { EstacionEnVivo } from '../../consultas/useEstacionesEnVivo';
import { decimal, etiqueta } from './texto';

export function VentasPorMedio({ porMedio }: { porMedio: NonNullable<NonNullable<EstacionEnVivo['hoy']>['porMedioDePago']> }) {
  const medios = Object.entries(porMedio);
  return (
    <section aria-labelledby="resumen-medios" className="resumen-seccion">
      <h3 id="resumen-medios">Ventas por medio de pago</h3>
      {medios.length === 0 ? (
        <p>Sin ventas hoy</p>
      ) : (
        <ul className="resumen-lista">
          {medios.map(([medio, monto]) => (
            <li key={medio} className="resumen-fila">
              <span>{etiqueta(medio)}</span>
              <Monto valor={decimal(monto)} />
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}

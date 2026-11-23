import { Pastilla } from '@grifo/compartido/ui';
import type { EstacionEnVivo } from '../../consultas/useEstacionesEnVivo';
import { Dinero } from '../../componentes/Dinero';

export function IslasYCajas({
  islas,
  cajas,
}: {
  islas: NonNullable<EstacionEnVivo['islas']>;
  cajas: NonNullable<EstacionEnVivo['cajasAbiertas']>;
}) {
  return (
    <section aria-labelledby="resumen-cajas" className="resumen-seccion">
      <h3 id="resumen-cajas">Islas y cajas abiertas</h3>
      <ul className="resumen-lista">
        {/* Sin id de isla o de caja la fila no se puede identificar de forma estable: se omite. */}
        {islas.flatMap((isla) =>
          isla.islaId === undefined
            ? []
            : [
                <li key={isla.islaId} className="resumen-fila">
                  <span>
                    {isla.nombre} ({isla.surtidores ?? 0} surtidores)
                  </span>
                  <Pastilla tono={isla.activa ? 'verde' : 'gris'}>{isla.activa ? 'Activa' : 'Inactiva'}</Pastilla>
                </li>,
              ],
        )}
      </ul>
      {cajas.length === 0 ? (
        <p>Sin cajas abiertas</p>
      ) : (
        <ul className="resumen-lista">
          {cajas.flatMap((caja) =>
            caja.cajaId === undefined
              ? []
              : [
                  <li key={caja.cajaId} className="resumen-fila">
                    <span>
                      <strong>{caja.operadorNombre ?? caja.operador}</strong> <span>{`Turno ${caja.turno ?? ''}`}</span>
                    </span>
                    <Dinero valor={caja.total} />
                  </li>,
                ],
          )}
        </ul>
      )}
    </section>
  );
}

import { Pastilla } from '@grifo/compartido/ui';
import type { EstacionEnVivo } from '../../consultas/useEstacionesEnVivo';
import { Dinero } from '../../componentes/Dinero';
import { horaDeLima } from '../../componentes/texto';

type Isla = NonNullable<EstacionEnVivo['islas']>[number];
type Caja = NonNullable<EstacionEnVivo['cajasAbiertas']>[number];
type Terminal = NonNullable<EstacionEnVivo['terminales']>[number];

const SIN_OPERADOR = 'Sin operador';

function DetalleDeCaja({ caja }: { caja: Caja }) {
  const hora = caja.desde ? horaDeLima(caja.desde) : '';
  const desde = hora === '' ? '' : ` desde las ${hora}`;
  // Sin cantidad de ventas no se inventa un 0: se omite esa parte.
  const ventas = caja.ventas === undefined ? '' : ` · ${caja.ventas} ventas`;
  return (
    <>
      <span className="resumen-isla__operador">{`${caja.operadorNombre ?? caja.operador ?? SIN_OPERADOR} · Terminal ${caja.terminalActual ?? ''}`.trimEnd()}</span>
      <span className="resumen-isla__detalle">{`Caja #${caja.cajaId}${caja.cajaId === undefined ? '' : ' abierta'}${desde}${ventas}`}</span>
      {caja.turno && <span className="resumen-isla__detalle">{`Turno ${caja.turno}`}</span>}
    </>
  );
}

/** Suma de las cajas abiertas, solo para mostrar; si ninguna trae total, no hay dato. */
function totalDeCajas(cajas: Caja[]): number | undefined {
  const totales = cajas.flatMap((c) => (c.total === undefined ? [] : [Math.round(c.total * 100)]));
  return totales.length === 0 ? undefined : totales.reduce((a, b) => a + b, 0) / 100;
}

type TarjetaProps = { titulo: string; cajas: Caja[]; terminales: Terminal[]; total: number | undefined };

function TarjetaDeIsla({ titulo, cajas, terminales, total }: TarjetaProps) {
  const atendiendo = cajas.length > 0;
  // Sin caja abierta, un ingreso que espera aprobación se muestra como «Por aprobar».
  const pendiente = atendiendo ? undefined : terminales.find((t) => t.ocupantePendiente);
  return (
    <article className="g-tarjeta resumen-isla">
      <div className="resumen-isla__cabecera">
        <h4 className="resumen-isla__nombre">{titulo}</h4>
        {pendiente ? (
          <Pastilla tono="ambar">Por aprobar</Pastilla>
        ) : (
          <Pastilla tono={atendiendo ? 'verde' : 'gris'}>{atendiendo ? 'Atendiendo' : SIN_OPERADOR}</Pastilla>
        )}
      </div>
      {atendiendo ? (
        cajas.map((caja) => <DetalleDeCaja key={caja.cajaId} caja={caja} />)
      ) : pendiente ? (
        <span className="resumen-isla__operador">{`Ingreso de ${pendiente.ocupanteNombre ?? pendiente.ocupante ?? 'un operador'} por aprobar`}</span>
      ) : (
        terminales.length > 0 && (
          <span className="resumen-isla__operador">{`${SIN_OPERADOR} · Terminal ${terminales.map((t) => t.codigo).join(', ')}`}</span>
        )
      )}
      <strong className="resumen-isla__total">
        <Dinero valor={cajas.length > 0 ? totalDeCajas(cajas) : total} />
      </strong>
    </article>
  );
}

/**
 * Una tarjeta por isla. El estado sale de los datos: «Atendiendo» si hay una caja abierta en una terminal
 * de la isla; «Por aprobar» si no hay caja y el ocupante de una terminal de la isla espera la aprobación de su ingreso.
 */
export function IslasYCajas({
  islas,
  cajas,
  terminales,
}: {
  islas: NonNullable<EstacionEnVivo['islas']>;
  cajas: NonNullable<EstacionEnVivo['cajasAbiertas']>;
  terminales: NonNullable<EstacionEnVivo['terminales']>;
}) {
  // Sin id de isla o de caja la tarjeta no se puede identificar de forma estable: se omite.
  const cajasConId = cajas.filter((c) => c.cajaId !== undefined);
  const terminalesDe = (isla: Isla) => terminales.filter((t) => t.isla !== undefined && (t.isla === isla.nombre || t.isla === isla.codigo));
  const deLaIsla = (isla: Isla) => {
    const codigos = new Set(terminalesDe(isla).map((t) => t.codigo));
    return cajasConId.filter((c) => c.terminalActual !== undefined && codigos.has(c.terminalActual));
  };
  const tarjetas = islas.flatMap((isla) => (isla.islaId === undefined ? [] : [{ isla, cajas: deLaIsla(isla) }]));
  // Una caja abierta que no se puede ubicar en ninguna isla igual se muestra: no se esconde dinero a la vista.
  const ubicadas = new Set(tarjetas.flatMap((t) => t.cajas.map((c) => c.cajaId)));
  const sueltas = cajasConId.filter((c) => !ubicadas.has(c.cajaId));
  return (
    <section aria-labelledby="resumen-cajas" className="resumen-islas">
      <h3 id="resumen-cajas" className="g-tarjeta__titulo">
        Islas y cajas
      </h3>
      <div className="resumen-islas__tarjetas">
        {tarjetas.map(({ isla, cajas: deEsta }) => (
          <TarjetaDeIsla key={isla.islaId} titulo={isla.nombre ?? isla.codigo ?? ''} cajas={deEsta} terminales={terminalesDe(isla)} total={isla.total} />
        ))}
        {sueltas.map((caja) => (
          <TarjetaDeIsla key={`caja-${caja.cajaId}`} titulo="Sin isla asignada" cajas={[caja]} terminales={[]} total={caja.total} />
        ))}
      </div>
      {tarjetas.length === 0 && sueltas.length === 0 && <p>Sin islas ni cajas abiertas</p>}
    </section>
  );
}

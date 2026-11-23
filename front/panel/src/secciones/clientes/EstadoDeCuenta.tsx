import { Campo, Pastilla, Tabla } from '@grifo/compartido/ui';
import { Dinero } from '../../componentes/Dinero';
import { fechaOGuion } from '../../componentes/texto';
import type { CargoACredito, CuentaDelMes, PeriodoDeCredito } from '../../consultas/useLinea';
import { datosDelMes, mesDe, nombreDeEstado } from './etiquetas';

type EstadoDeCuentaProps = {
  cuenta: CuentaDelMes;
  periodos: ReadonlyArray<PeriodoDeCredito>;
  /** El mes elegido en el selector (`AAAA-MM`). */
  mes: string;
  /** `cuenta` es la del mes anterior mientras llega la del elegido: se rotula con su mes y no con el elegido. */
  obsoleta?: boolean;
  alElegirMes: (mes: string) => void;
};

/** El estado de cuenta de un mes: selector de período, resumen (cargado, pagado, pendiente) y las ventas a crédito. */
export function EstadoDeCuenta({ cuenta, periodos, mes, obsoleta = false, alElegirMes }: EstadoDeCuentaProps) {
  const opciones = periodos.map((p) => ({ mes: mesDe(p.mes) ?? '', estado: p.estado }));
  // El mes elegido siempre es una opción, aunque aún no figure en los períodos; con datos de otro mes no se
  // le pone el estado de ese otro mes.
  if (!opciones.some((o) => o.mes === mes)) opciones.unshift({ mes, estado: obsoleta ? undefined : cuenta.estado });
  const mesDeLosDatos = mesDe(cuenta.mes) ?? mes;
  const delMes = datosDelMes(cuenta.estado);

  return (
    <section aria-labelledby="clientes-cuenta" className="g-tarjeta clientes-tabla">
      <div className="clientes-cuenta__cabecera">
        <h2 id="clientes-cuenta" className="g-tarjeta__titulo">
          Estado de cuenta
        </h2>
        <Campo etiqueta="Mes">
          <select name="mes" value={mes} onChange={(e) => alElegirMes(e.target.value)}>
            {opciones.map((o) => (
              <option key={o.mes} value={o.mes}>
                {o.estado == null ? o.mes : `${o.mes} · ${nombreDeEstado(o.estado)}`}
              </option>
            ))}
          </select>
        </Campo>
      </div>
      <p role="group" aria-label="Resumen del mes" className="clientes-resumen">
        <span>Mes {mesDeLosDatos}:</span>
        {/* La región existe siempre, para que el lector de pantalla anuncie el texto cuando aparece. */}
        <span role="status">{obsoleta ? `Cargando ${mes}…` : ''}</span>
        <span>
          cargado <Dinero valor={cuenta.cargado} />
        </span>
        <span>
          pagado <Dinero valor={cuenta.pagado} />
        </span>
        <span>
          pendiente <Dinero valor={cuenta.pendiente} />
        </span>
        <Pastilla tono={delMes.tono}>{delMes.texto}</Pastilla>
      </p>
      <Tabla<CargoACredito>
        nombre="Cargos a crédito del mes"
        filas={cuenta.cargos ?? []}
        clave={(c) => c.ventaId ?? 0}
        vacio="Sin ventas a crédito en este mes."
        columnas={[
          { clave: 'fecha', titulo: 'Fecha', encabezadoDeFila: true, celda: (c) => fechaOGuion(c.fechaHora) },
          {
            clave: 'comprobante',
            titulo: 'Comprobante',
            celda: (c) => (
              <>
                {c.comprobante ?? '—'}
                {c.anulada === true && <Pastilla tono="gris">Anulada</Pastilla>}
              </>
            ),
          },
          { clave: 'placa', titulo: 'Placa', celda: (c) => c.placa ?? '—' },
          { clave: 'km', titulo: 'Km', alinear: 'fin', celda: (c) => (c.kilometraje == null ? '—' : String(c.kilometraje)) },
          { clave: 'combustible', titulo: 'Combustible', celda: (c) => c.combustibles ?? '—' },
          { clave: 'monto', titulo: 'A crédito', alinear: 'fin', celda: (c) => <Dinero valor={c.monto} /> },
          { clave: 'sunat', titulo: 'SUNAT', celda: (c) => (c.estadoSunat == null ? '—' : nombreDeEstado(c.estadoSunat)) },
        ]}
      />
    </section>
  );
}

import { Campo, Pastilla, Tabla } from '@grifo/compartido/ui';
import { Dinero } from '../../componentes/Dinero';
import { fechaOGuion } from '../../componentes/texto';
import type { CargoACredito, CuentaDelMes, PeriodoDeCredito } from '../../consultas/useLinea';
import { datosDelMes, mesDe, nombreDeEstado } from './etiquetas';

type EstadoDeCuentaProps = {
  cuenta: CuentaDelMes;
  periodos: ReadonlyArray<PeriodoDeCredito>;
  /** El mes mostrado (`AAAA-MM`). */
  mes: string;
  alElegirMes: (mes: string) => void;
};

/** El estado de cuenta de un mes: selector de período, resumen (cargado, pagado, pendiente) y las ventas a crédito. */
export function EstadoDeCuenta({ cuenta, periodos, mes, alElegirMes }: EstadoDeCuentaProps) {
  const opciones = periodos.map((p) => ({ mes: mesDe(p.mes) ?? '', estado: p.estado }));
  // El mes mostrado siempre es una opción, aunque aún no figure en los períodos.
  if (!opciones.some((o) => o.mes === mes)) opciones.unshift({ mes, estado: cuenta.estado });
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
                {`${o.mes} · ${nombreDeEstado(o.estado)}`}
              </option>
            ))}
          </select>
        </Campo>
      </div>
      <p role="status" aria-label="Resumen del mes" className="clientes-resumen">
        <span>Mes {mes}:</span>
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

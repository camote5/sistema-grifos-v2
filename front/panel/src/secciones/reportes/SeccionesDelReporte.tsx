import { Pastilla, Tabla, formatoVolumen } from '@grifo/compartido/ui';
import type { ReactNode } from 'react';
import { Dinero } from '../../componentes/Dinero';
import { decimal, etiqueta, textoDeDiferencia, textoDeVolumenes } from '../../componentes/texto';
import type { Reporte } from '../../consultas/useReporte';

const GAL = (valor: number | null | undefined) => formatoVolumen(decimal(valor) ?? '0', 'GAL');

function Seccion({ id, titulo, children }: { id: string; titulo: string; children: ReactNode }) {
  return (
    <section aria-labelledby={id} className="g-tarjeta reportes-seccion">
      <h2 id={id} className="g-tarjeta__titulo">
        {titulo}
      </h2>
      {children}
    </section>
  );
}

function Dato({ titulo, children }: { titulo: string; children: ReactNode }) {
  return (
    <div>
      <dt>{titulo}</dt>
      <dd>{children}</dd>
    </div>
  );
}

/** Variación en porcentaje con flecha y texto (nunca solo color); la API manda `null` si antes no hubo ventas. */
function Variacion({ valor, sinDato }: { valor: number | null | undefined; sinDato: string }) {
  const texto = decimal(valor);
  if (texto === null) return <>{sinDato}</>;
  if (Number(texto) === 0) return <>0 %</>;
  const baja = texto.startsWith('-');
  return (
    <>
      <span aria-hidden="true">{baja ? '▼' : '▲'}</span> {`${baja ? texto : `+${texto}`} %`}
    </>
  );
}

function Diferencia({ valor }: { valor: number | null | undefined }) {
  const texto = textoDeDiferencia(valor);
  if (texto === null) return <span>—</span>;
  return <Pastilla tono={texto === 'Cuadra' ? 'verde' : texto.startsWith('Faltan') ? 'rojo' : 'ambar'}>{texto}</Pastilla>;
}

const filasDe = <T,>(lista: ReadonlyArray<T> | null | undefined): ReadonlyArray<T> => lista ?? [];

/** Indicadores de arriba: lo que más se mira de un reporte, tal como lo calculó la API. */
export function IndicadoresDelReporte({ reporte }: { reporte: Reporte }) {
  const { ventas, comparacion, combustible, cajas } = reporte;
  return (
    <section aria-label="Indicadores del reporte" className="reportes-indicadores">
      <article className="g-tarjeta reportes-indicador">
        <p className="reportes-indicador__titulo">Ventas</p>
        <strong className="reportes-indicador__valor">
          <Dinero valor={ventas.total ?? 0} />
        </strong>
        <span className="reportes-indicador__detalle">
          <Variacion valor={comparacion?.variacionTotal} sinDato="Sin ventas en el período anterior" />
        </span>
      </article>
      <article className="g-tarjeta reportes-indicador">
        <p className="reportes-indicador__titulo">Volumen</p>
        <strong className="reportes-indicador__valor">{textoDeVolumenes(combustible.volumenes, combustible.galones)}</strong>
      </article>
      <article className="g-tarjeta reportes-indicador">
        <p className="reportes-indicador__titulo">Transacciones</p>
        <strong className="reportes-indicador__valor">{ventas.cantidad}</strong>
        <span className="reportes-indicador__detalle">
          {ventas.anuladas} {ventas.anuladas === 1 ? 'anulada' : 'anuladas'}
        </span>
      </article>
      <article className="g-tarjeta reportes-indicador">
        <p className="reportes-indicador__titulo">Diferencia de cajas</p>
        <strong className="reportes-indicador__valor">
          <Diferencia valor={cajas.diferenciaTotal ?? 0} />
        </strong>
        <span className="reportes-indicador__detalle">
          {cajas.cerradas} {cajas.cerradas === 1 ? 'cerrada' : 'cerradas'} · {cajas.abiertas} {cajas.abiertas === 1 ? 'abierta' : 'abiertas'}
        </span>
      </article>
    </section>
  );
}

/** Las secciones del reporte, como en Django. Ninguna cifra se suma ni se recalcula aquí: todas vienen de la API. */
export function SeccionesDelReporte({ reporte }: { reporte: Reporte }) {
  const { ventas, comparacion, combustible, cajas, comprobantes } = reporte;
  const anterior = comparacion?.periodoAnterior ?? 'el período anterior';
  const conAnterior = (comparacion?.ventasAnterior ?? 0) > 0;
  const estados = Object.entries(comprobantes.porEstado ?? {}).filter(([, n]) => n > 0);
  const notas = comprobantes.notasDeCredito ?? 0;

  return (
    <>
      <Seccion id="rep-ventas" titulo="Ventas">
        <dl className="reportes-datos">
          <Dato titulo="Cantidad">{ventas.cantidad}</Dato>
          <Dato titulo="Anuladas">{ventas.anuladas}</Dato>
          <Dato titulo="Total">
            <Dinero valor={ventas.total} />
          </Dato>
          <Dato titulo="Gravada">
            <Dinero valor={ventas.gravada} />
          </Dato>
          <Dato titulo="IGV">
            <Dinero valor={ventas.igv} />
          </Dato>
        </dl>
        <div className="reportes-columnas">
          <Tabla
            nombre="Ventas por medio de pago"
            filas={Object.entries(ventas.porMedioDePago ?? {})}
            clave={([medio]) => medio}
            columnas={[
              { clave: 'medio', titulo: 'Medio de pago', encabezadoDeFila: true, celda: ([medio]) => etiqueta(medio) },
              { clave: 'monto', titulo: 'Monto', alinear: 'fin', celda: ([, monto]) => <Dinero valor={monto} /> },
            ]}
          />
          <Tabla
            nombre="Ventas por comprobante"
            filas={Object.entries(ventas.porComprobante ?? {})}
            clave={([tipo]) => tipo}
            columnas={[
              { clave: 'tipo', titulo: 'Comprobante', encabezadoDeFila: true, celda: ([tipo]) => etiqueta(tipo) },
              { clave: 'monto', titulo: 'Monto', alinear: 'fin', celda: ([, monto]) => <Dinero valor={monto} /> },
            ]}
          />
        </div>
      </Seccion>

      <Seccion id="rep-comparacion" titulo="Comparación con el período anterior">
        {conAnterior ? (
          <dl className="reportes-datos">
            <Dato titulo="Período anterior">{anterior}</Dato>
            <Dato titulo="Ventas">{comparacion?.ventasAnterior}</Dato>
            <Dato titulo="Total">
              <Dinero valor={comparacion?.totalAnterior} />
            </Dato>
            <Dato titulo="Volumen">{GAL(comparacion?.galonesAnterior)}</Dato>
            <Dato titulo="Variación del total">
              <Variacion valor={comparacion?.variacionTotal} sinDato="Sin dato" />
            </Dato>
            <Dato titulo="Variación del volumen">
              <Variacion valor={comparacion?.variacionGalones} sinDato="Sin dato" />
            </Dato>
          </dl>
        ) : (
          <p>{`Sin ventas en ${anterior}`}</p>
        )}
      </Seccion>

      <Seccion id="rep-combustible" titulo="Combustible">
        <Tabla
          nombre="Combustible por producto"
          filas={filasDe(combustible.porProducto)}
          clave={(p) => p.codigo ?? p.nombre ?? ''}
          columnas={[
            { clave: 'nombre', titulo: 'Combustible', encabezadoDeFila: true, celda: (p) => p.nombre },
            { clave: 'cantidad', titulo: 'Cantidad', alinear: 'fin', celda: (p) => formatoVolumen(decimal(p.galones) ?? '0', p.unidad ?? 'GAL') },
            { clave: 'importe', titulo: 'Importe', alinear: 'fin', celda: (p) => <Dinero valor={p.importe} /> },
          ]}
        />
        <p className="reportes-nota">Volumen por unidad: {textoDeVolumenes(combustible.volumenes, combustible.galones)}</p>
      </Seccion>

      <Seccion id="rep-inventario" titulo="Inventario">
        <Tabla
          nombre="Inventario por tanque"
          filas={filasDe(reporte.inventario)}
          clave={(t) => t.tanqueId ?? t.tanque ?? ''}
          columnas={[
            { clave: 'tanque', titulo: 'Tanque', encabezadoDeFila: true, celda: (t) => `${t.tanque ?? ''} · ${t.producto ?? ''}` },
            { clave: 'stock', titulo: 'Stock', alinear: 'fin', celda: (t) => GAL(t.stockGal) },
            { clave: 'medido', titulo: 'Medido', alinear: 'fin', celda: (t) => (t.medidoGal == null ? '—' : GAL(t.medidoGal)) },
            {
              clave: 'merma',
              titulo: 'Merma',
              alinear: 'fin',
              celda: (t) => (t.mermaCalculada ? `${GAL(t.mermaGal)} (${decimal(t.mermaPorcentaje) ?? '0'} %)` : '—'),
            },
          ]}
        />
      </Seccion>

      <Seccion id="rep-operadores" titulo="Operadores">
        <Tabla
          nombre="Operadores"
          filas={filasDe(reporte.operadores)}
          clave={(o) => o.operador ?? o.nombre ?? ''}
          columnas={[
            { clave: 'nombre', titulo: 'Operador', encabezadoDeFila: true, celda: (o) => o.nombre },
            { clave: 'terminales', titulo: 'Terminales', celda: (o) => (o.terminales ?? []).join(', ') },
            { clave: 'ventas', titulo: 'Ventas', alinear: 'fin', celda: (o) => o.ventas },
            { clave: 'volumen', titulo: 'Volumen', alinear: 'fin', celda: (o) => textoDeVolumenes(o.volumenes, o.galones) },
            { clave: 'total', titulo: 'Total', alinear: 'fin', celda: (o) => <Dinero valor={o.total} /> },
          ]}
        />
      </Seccion>

      <Seccion id="rep-cajas" titulo="Cajas">
        <dl className="reportes-datos">
          <Dato titulo="Abiertas">{cajas.abiertas}</Dato>
          <Dato titulo="Cerradas">{cajas.cerradas}</Dato>
          <Dato titulo="Diferencia total">
            <Diferencia valor={cajas.diferenciaTotal} />
          </Dato>
        </dl>
        <Tabla
          nombre="Cierres de caja"
          filas={filasDe(cajas.cierres)}
          clave={(c) => c.cajaId ?? 0}
          columnas={[
            { clave: 'cierre', titulo: 'Cierre', encabezadoDeFila: true, celda: (c) => `${c.operador ?? ''} · ${c.turno ?? ''}` },
            { clave: 'esperado', titulo: 'Esperado', alinear: 'fin', celda: (c) => <Dinero valor={c.esperado} /> },
            { clave: 'contado', titulo: 'Contado', alinear: 'fin', celda: (c) => <Dinero valor={c.contado} /> },
            { clave: 'diferencia', titulo: 'Diferencia', celda: (c) => <Diferencia valor={c.diferencia} /> },
          ]}
        />
      </Seccion>

      <Seccion id="rep-comprobantes" titulo="Comprobantes">
        {estados.length === 0 && notas === 0 ? (
          <p>Sin datos</p>
        ) : (
          <p className="reportes-pastillas">
            {estados.map(([estado, n]) => (
              <Pastilla key={estado} tono={estado === 'RECHAZADO' ? 'rojo' : estado === 'ACEPTADO' ? 'verde' : 'gris'}>{`${etiqueta(estado)}: ${n}`}</Pastilla>
            ))}
            {notas > 0 && (
              <Pastilla tono="rojo">
                {notas} {notas === 1 ? 'nota' : 'notas'} de crédito · <Dinero valor={comprobantes.totalAnulado} />
              </Pastilla>
            )}
          </p>
        )}
        {filasDe(comprobantes.rechazados).length > 0 && (
          <ul className="reportes-rechazados" aria-label="Comprobantes rechazados">
            {filasDe(comprobantes.rechazados).map((r) => (
              <li key={r.numero}>
                {r.numero} · <Dinero valor={r.total} /> · {r.mensaje}
              </li>
            ))}
          </ul>
        )}
      </Seccion>
    </>
  );
}

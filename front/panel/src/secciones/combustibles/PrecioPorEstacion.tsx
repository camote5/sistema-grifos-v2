import { Boton, Pastilla, Tabla, formatoFechaHora } from '@grifo/compartido/ui';
import { mensajeDeError } from '../../componentes/Aviso';
import { Dinero } from '../../componentes/Dinero';
import { usePreciosPorEstacion } from '../../consultas/useProductos';

/**
 * «Precio por estación»: solo lectura. Con ms-precios cada estación cobra el precio que él publica; si una no tiene
 * propio, cobra el de toda la empresa. El precio no se cambia aquí.
 */
export function PrecioPorEstacion({ productoId }: { productoId: number }) {
  const consulta = usePreciosPorEstacion(productoId);
  const filas = consulta.data ?? [];
  const hayPropios = filas.some((fila) => fila.origen === 'ESTACION');
  return (
    <section aria-labelledby="producto-por-estacion" className="g-tarjeta combustibles-tarjeta">
      <h2 id="producto-por-estacion" className="g-tarjeta__titulo">
        Precio por estación
      </h2>
      {consulta.isError ? (
        <div role="alert" className="panel-error">
          <p>{mensajeDeError(consulta.error, 'No se pudo cargar el precio por estación')}</p>
          <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
        </div>
      ) : (
        <>
          <Tabla
            nombre="Precio por estación"
            filas={filas}
            clave={(fila) => String(fila.estacionId ?? fila.estacionCodigo ?? '')}
            vacio={consulta.data === undefined ? 'Cargando…' : 'Ninguna estación tiene precio todavía.'}
            columnas={[
              {
                clave: 'estacion',
                titulo: 'Estación',
                encabezadoDeFila: true,
                celda: (fila) => `${fila.estacionCodigo ?? ''} · ${fila.estacionNombre ?? ''}`,
              },
              { clave: 'precio', titulo: 'Precio', alinear: 'fin', celda: (fila) => <Dinero valor={fila.precio} /> },
              {
                clave: 'desde',
                titulo: 'Vigente desde',
                celda: (fila) => (fila.vigenteDesde == null ? '—' : formatoFechaHora(fila.vigenteDesde)),
              },
              {
                clave: 'origen',
                titulo: 'Origen',
                celda: (fila) =>
                  fila.origen === 'ESTACION' ? <Pastilla tono="verde">Propio</Pastilla> : <Pastilla tono="gris">Empresa</Pastilla>,
              },
            ]}
          />
          {hayPropios && (
            <p className="combustibles-ayuda">
              Solo lectura: estas estaciones cobran el precio que publica ms-precios. «Empresa» es el precio general, que
              cobra la estación que aún no tiene uno propio.
            </p>
          )}
        </>
      )}
    </section>
  );
}

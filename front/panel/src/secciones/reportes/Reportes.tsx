import { ErrorDeApi } from '@grifo/compartido/api';
import { Boton } from '@grifo/compartido/ui';
import { useSearchParams } from 'react-router';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { SelectorDeEstacion } from '../../componentes/SelectorDeEstacion';
import { guardar } from '../../consultas/useAccionesDeComprobante';
import { useEstacionElegida } from '../../consultas/useEstacionElegida';
import { useReporte } from '../../consultas/useReporte';
import type { TipoDeReporte } from '../../consultas/useReporte';
import { reporteACsv } from './csv';
import { IndicadoresDelReporte, SeccionesDelReporte } from './SeccionesDelReporte';
import { SelectorDePeriodo, TIPOS } from './SelectorDePeriodo';
import type { Alcance } from './SelectorDePeriodo';
import './reportes.css';
import '../cajas/cajas.css';

const leerTipo = (valor: string | null): TipoDeReporte => TIPOS.find((t) => t.tipo === valor)?.tipo ?? 'diario';

function fechaCorta(iso: string | null | undefined): string {
  return iso ? iso.split('-').reverse().join('/') : '';
}

export function Reportes() {
  const [parametros, fijarParametros] = useSearchParams();
  const tipo = leerTipo(parametros.get('tipo'));
  const claveDeUrl = parametros.get('clave') ?? '';
  const alcance: Alcance = parametros.get('alcance') === 'todas' ? 'todas' : 'estacion';
  const { estacionId: elegida, listo } = useEstacionElegida();
  // «Esta estación» es la elegida en el selector del panel; «Todas» no filtra.
  const consulta = useReporte(tipo, claveDeUrl || undefined, alcance === 'estacion' ? elegida : undefined, alcance === 'todas' || listo);
  const reporte = consulta.data;

  // Las pestañas cambian el tipo y reinician la clave; conservan la estación y el alcance.
  const hrefDeTipo = (nuevo: TipoDeReporte) => {
    const siguientes = new URLSearchParams();
    const estacion = parametros.get('estacion');
    if (estacion !== null) siguientes.set('estacion', estacion);
    if (alcance === 'todas') siguientes.set('alcance', 'todas');
    siguientes.set('tipo', nuevo);
    return `?${siguientes}`;
  };

  function filtrar(cambio: { clave: string; alcance: Alcance }) {
    fijarParametros((previos) => {
      const siguientes = new URLSearchParams(previos);
      if (cambio.clave === '') siguientes.delete('clave');
      else siguientes.set('clave', cambio.clave);
      if (cambio.alcance === 'todas') siguientes.set('alcance', 'todas');
      else siguientes.delete('alcance');
      return siguientes;
    });
  }

  const periodo = reporte?.periodo;
  const subtitulo =
    periodo === undefined
      ? 'Ventas, combustible, cajas y comprobantes de un período'
      : `${fechaCorta(periodo.desde)}${periodo.desde !== periodo.hasta ? ` al ${fechaCorta(periodo.hasta)}` : ''} · ${periodo.estacionCodigo ?? 'todas las estaciones'}`;

  return (
    <div className="reportes cajas">
      <CabeceraDePagina titulo="Reportes" subtitulo={subtitulo}>
        <SelectorDeEstacion />
        <Boton
          className="reportes-csv"
          disabled={reporte === undefined}
          onClick={() =>
            reporte &&
            guardar(
              new Blob([reporteACsv(reporte)], { type: 'text/csv;charset=utf-8' }),
              `reporte-${reporte.periodo.tipo.toLowerCase()}-${reporte.periodo.clave}.csv`,
            )
          }
        >
          Descargar CSV
        </Boton>
      </CabeceraDePagina>
      <SelectorDePeriodo
        tipo={tipo}
        clave={claveDeUrl || (reporte?.periodo.clave ?? '')}
        alcance={alcance}
        hrefDeTipo={hrefDeTipo}
        alFiltrar={filtrar}
      />
      {consulta.isError && (
        // El mensaje de la API (por ejemplo una clave inválida); los controles de arriba siguen usables.
        <div role="alert" className="cajas-error">
          <p>{consulta.error instanceof ErrorDeApi ? consulta.error.detalle : 'No se pudo cargar el reporte'}</p>
          <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
        </div>
      )}
      {reporte === undefined ? (
        !consulta.isError && <p aria-busy="true">Cargando…</p>
      ) : (
        <>
          <IndicadoresDelReporte reporte={reporte} />
          <SeccionesDelReporte reporte={reporte} />
        </>
      )}
    </div>
  );
}

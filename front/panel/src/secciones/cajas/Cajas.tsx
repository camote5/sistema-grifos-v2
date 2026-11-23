import { ErrorDeApi } from '@grifo/compartido/api';
import type { FiltrosCajas } from '@grifo/compartido/api';
import { Boton, Campo } from '@grifo/compartido/ui';
import { useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { SelectorDeEstacion } from '../../componentes/SelectorDeEstacion';
import { useCajas } from '../../consultas/useCajas';
import { useEstacionElegida } from '../../consultas/useEstacionElegida';
import { hoyEnLima } from '../comprobantes/filtrosDeUrl';
import { TablaDeCajas } from './TablaDeCajas';
import './cajas.css';

type Estado = FiltrosCajas['estado'];

const PESTANAS: ReadonlyArray<{ estado: Estado; nombre: string; vacio: string }> = [
  { estado: 'ENTREGADO', nombre: 'Por cerrar', vacio: 'No hay cajas por cerrar' },
  { estado: 'ABIERTO', nombre: 'Abiertas', vacio: 'No hay cajas abiertas' },
  { estado: 'CERRADO', nombre: 'Cerradas', vacio: 'No hay cajas cerradas en esa fecha' },
];

function leerEstado(parametros: URLSearchParams): Estado {
  return PESTANAS.find((p) => p.estado === parametros.get('estado'))?.estado ?? 'ENTREGADO';
}

export function Cajas() {
  const [parametros, fijarParametros] = useSearchParams();
  const { estacionId, listo } = useEstacionElegida();
  const estado = leerEstado(parametros);
  const fecha = estado === 'CERRADO' ? parametros.get('fecha') || hoyEnLima() : undefined;
  const consulta = useCajas(
    { estado, ...(fecha !== undefined && { fecha }), ...(estacionId !== undefined && { estacionId }) },
    listo,
  );
  const pestana = PESTANAS.find((p) => p.estado === estado)!;

  // Los enlaces de las pestañas cambian el estado y conservan la estación; «Cerradas» parte de hoy.
  const hacia = (nuevo: Estado) => {
    const siguientes = new URLSearchParams();
    const elegida = parametros.get('estacion');
    if (elegida !== null) siguientes.set('estacion', elegida);
    siguientes.set('estado', nuevo);
    if (nuevo === 'CERRADO') siguientes.set('fecha', hoyEnLima());
    return `?${siguientes}`;
  };

  return (
    <div className="cajas">
      <CabeceraDePagina
        titulo="Turnos y cajas"
        subtitulo="Cada operador cuadra su propia caja. Las entregadas esperan tu conteo y cierre."
      >
        <SelectorDeEstacion />
      </CabeceraDePagina>
      <div className="cajas-barra">
        <nav aria-label="Estado de las cajas" className="cajas-pestanas">
          {PESTANAS.map((p) => (
            <Link key={p.estado} to={hacia(p.estado)} aria-current={p.estado === estado ? 'page' : undefined}>
              {p.nombre}
            </Link>
          ))}
        </nav>
        {fecha !== undefined && (
          <FiltroDeFecha
            fecha={fecha}
            alFiltrar={(nueva) =>
              fijarParametros((previos) => {
                const siguientes = new URLSearchParams(previos);
                siguientes.set('fecha', nueva);
                return siguientes;
              })
            }
          />
        )}
      </div>
      {consulta.isError && (
        <div role="alert" className="cajas-error">
          <p>{consulta.error instanceof ErrorDeApi ? consulta.error.detalle : 'No se pudieron cargar las cajas'}</p>
          <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
        </div>
      )}
      <section aria-label={pestana.nombre} className="g-tarjeta cajas-lista">
        {consulta.data === undefined ? (
          !consulta.isError && <p aria-busy="true">Cargando…</p>
        ) : (
          <TablaDeCajas cajas={consulta.data} vacio={pestana.vacio} />
        )}
      </section>
    </div>
  );
}

/** Fecha de las cajas cerradas: se aplica con «Filtrar» (como los filtros de Comprobantes). */
function FiltroDeFecha({ fecha, alFiltrar }: { fecha: string; alFiltrar: (fecha: string) => void }) {
  const [borrador, setBorrador] = useState(fecha);
  const [deUrl, setDeUrl] = useState(fecha);
  if (deUrl !== fecha) {
    setDeUrl(fecha);
    setBorrador(fecha);
  }
  return (
    <search>
      <form
        className="g-tarjeta cajas-filtro"
        aria-label="Fecha de las cajas cerradas"
        onSubmit={(evento) => {
          evento.preventDefault();
          alFiltrar(borrador || fecha);
        }}
      >
        <Campo etiqueta="Fecha">
          <input type="date" name="fecha" value={borrador} onChange={(e) => setBorrador(e.target.value)} />
        </Campo>
        <Boton type="submit" variante="primario">
          Filtrar
        </Boton>
      </form>
    </search>
  );
}

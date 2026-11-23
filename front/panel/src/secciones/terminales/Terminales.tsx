import { ErrorDeApi } from '@grifo/compartido/api';
import { Boton, Pastilla } from '@grifo/compartido/ui';
import { Link, useLocation } from 'react-router';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { SelectorDeEstacion } from '../../componentes/SelectorDeEstacion';
import { fechaOGuion } from '../../componentes/texto';
import { useEstacionElegida } from '../../consultas/useEstacionElegida';
import { useTerminales } from '../../consultas/useTerminales';
import type { DatosDeTerminal } from '../../consultas/useTerminales';
import { EstadoDeTerminal } from './EstadoDeTerminal';
import './terminales.css';

function Ocupante({ terminal }: { terminal: DatosDeTerminal }) {
  const ocupante = terminal.ocupante;
  if (ocupante != null) {
    return ocupante.pendiente ? (
      <p className="terminales-suave">
        <Pastilla tono="ambar">Por aprobar</Pastilla> Ingreso de <strong>{ocupante.nombre}</strong> desde {fechaOGuion(ocupante.desde)}
      </p>
    ) : (
      <p className="terminales-suave">
        Trabajando: <strong>{ocupante.nombre}</strong> desde {fechaOGuion(ocupante.desde)}
      </p>
    );
  }
  return (
    <p className="terminales-suave">
      {terminal.activada ? `Libre · equipo activado el ${fechaOGuion(terminal.activadaEn)}` : 'Sin equipo vinculado'}
    </p>
  );
}

/** Las terminales numeradas de cada isla, en cuadros: cada una lleva a su detalle. Las ven el administrador y el dueño. */
export function Terminales() {
  const { estacionId, listo } = useEstacionElegida();
  const consulta = useTerminales(estacionId, listo);
  const { search } = useLocation();

  // Por isla; dentro de cada una, por número (sin número al final) y luego por código.
  const porIsla = new Map<string, DatosDeTerminal[]>();
  for (const t of [...(consulta.data ?? [])].sort((a, b) => (a.numero ?? 99) - (b.numero ?? 99) || (a.codigo ?? '').localeCompare(b.codigo ?? ''))) {
    const isla = t.islaCodigo ?? 'Sin isla';
    porIsla.set(isla, [...(porIsla.get(isla) ?? []), t]);
  }

  return (
    <div className="terminales">
      <CabeceraDePagina
        titulo="Terminales"
        subtitulo="Cada isla tiene dos terminales con número fijo. Un equipo nuevo se activa con «Registrar terminal» y se aprueba en Solicitudes de ingreso. Entra a una terminal para ver su equipo y su historial."
      >
        <SelectorDeEstacion />
      </CabeceraDePagina>
      {consulta.isError && (
        <div role="alert" className="panel-error">
          <p>{consulta.error instanceof ErrorDeApi ? consulta.error.detalle : 'No se pudieron cargar las terminales'}</p>
          <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
        </div>
      )}
      {consulta.data === undefined ? (
        !consulta.isError && <p aria-busy="true">Cargando…</p>
      ) : porIsla.size === 0 ? (
        <p className="g-tarjeta">Esta estación aún no tiene terminales.</p>
      ) : (
        [...porIsla].map(([isla, terminales]) => (
          <section key={isla} className="terminales-isla" aria-label={`Isla ${isla}`}>
            <h2>{isla === 'Sin isla' ? isla : `Isla ${isla}`}</h2>
            <ul className="terminales-cuadros">
              {terminales.map((t) => (
                <li key={t.id}>
                  <Link className="g-tarjeta terminales-cuadro" to={{ pathname: `/terminales/${t.id}`, search }}>
                    <span className="terminales-cuadro__cabeza">
                      <strong>{t.codigo}</strong>
                      <EstadoDeTerminal terminal={t} />
                    </span>
                    <span>{t.nombre}</span>
                    <Ocupante terminal={t} />
                  </Link>
                </li>
              ))}
            </ul>
          </section>
        ))
      )}
    </div>
  );
}

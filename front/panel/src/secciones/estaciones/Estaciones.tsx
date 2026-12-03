import { ErrorDeApi } from '@grifo/compartido/api';
import { useSesion } from '@grifo/compartido/sesion';
import { Boton, Pastilla } from '@grifo/compartido/ui';
import { Link, useLocation } from 'react-router';
import { ZonaDeAviso, useAvisoDeNavegacion } from '../../componentes/Aviso';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { fechaOGuion } from '../../componentes/texto';
import { useEmpresa, useEstaciones } from '../../consultas/useEstaciones';
import type { EstacionDeLista } from '../../consultas/useEstaciones';
import { Bloqueo } from './Bloqueo';
import './estaciones.css';

function Estado({ estacion }: { estacion: EstacionDeLista }) {
  if (estacion.activo === false) return <Pastilla tono="gris">Inactiva</Pastilla>;
  return estacion.bloqueada ? <Pastilla tono="rojo">Bloqueada</Pastilla> : <Pastilla tono="verde">En operación</Pastilla>;
}

/** Las estaciones con su estado. Las ven el administrador y el dueño; solo el dueño bloquea y solo el administrador cambia datos. */
export function Estaciones() {
  const { estado } = useSesion();
  const esAdmin = estado.tipo === 'activa' && estado.usuario.rol === 'ADMIN';
  // El bloqueo de emergencia es una decisión del dueño (03/12/26): al administrador la API le responde 403.
  const esDueno = estado.tipo === 'activa' && estado.usuario.rol === 'DUENO';
  const { search } = useLocation();
  const consulta = useEstaciones();
  const empresa = useEmpresa();
  const [aviso, avisar] = useAvisoDeNavegacion();
  // Un 404 quiere decir que aún no se registró la empresa emisora.
  const sinEmpresa = empresa.error instanceof ErrorDeApi && empresa.error.estado === 404;

  return (
    <div className="estaciones">
      <CabeceraDePagina
        titulo="Estaciones"
      >
        {esAdmin && (
          <>
            <Link className="g-boton g-boton--secundario estaciones-enlace" to={{ pathname: '/empresa', search }}>
              Empresa emisora
            </Link>
            <Link className="g-boton g-boton--primario estaciones-enlace" to={{ pathname: '/estaciones/nueva', search }}>
              Nueva estación
            </Link>
          </>
        )}
      </CabeceraDePagina>
      <ZonaDeAviso aviso={aviso} />
      {sinEmpresa && (
        <p className="g-tarjeta" role="note">
          Faltan los datos de la empresa emisora: sin ellos los comprobantes no se envían a SUNAT.{' '}
          {esAdmin && <Link to={{ pathname: '/empresa', search }}>Registrarlos</Link>}
        </p>
      )}
      {empresa.data !== undefined && (
        <p className="estaciones-suave">
          Emisor: <strong>{empresa.data.razonSocial}</strong> · RUC {empresa.data.ruc}
        </p>
      )}
      {consulta.isError && (
        <div role="alert" className="panel-error">
          <p>{consulta.error instanceof ErrorDeApi ? consulta.error.detalle : 'No se pudieron cargar las estaciones'}</p>
          <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
        </div>
      )}
      {consulta.data === undefined ? (
        !consulta.isError && <p aria-busy="true">Cargando…</p>
      ) : consulta.data.length === 0 ? (
        <p className="g-tarjeta">No hay estaciones registradas.</p>
      ) : (
        <ul className="estaciones-tarjetas">
          {consulta.data.map((e) => (
            <li key={e.id}>
              <article
                aria-label={e.nombre}
                className={`g-tarjeta estaciones-tarjeta${e.bloqueada ? ' estaciones-tarjeta--bloqueada' : ''}`}
              >
                <div className="estaciones-cabeza">
                  <div>
                    <h2>
                      {e.nombre} <span className="estaciones-suave">{e.codigo}</span>
                    </h2>
                    <p className="estaciones-suave">
                      {e.direccion} · anexo SUNAT {e.codigoSunat}
                    </p>
                  </div>
                  <Estado estacion={e} />
                </div>
                {e.bloqueada && (
                  <p>
                    Bloqueada desde {fechaOGuion(e.bloqueadaEn)}
                    {e.bloqueoMotivo != null && `: ${e.bloqueoMotivo}`}
                  </p>
                )}
                <div className="estaciones-acciones">
                  {esDueno && <Bloqueo estacion={e} onAviso={avisar} />}
                  {esAdmin && (
                    <Link
                      className="g-boton g-boton--secundario estaciones-enlace"
                      to={{ pathname: `/estaciones/${e.id}`, search }}
                      aria-label={`Editar ${e.nombre}`}
                    >
                      Editar
                    </Link>
                  )}
                </div>
              </article>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

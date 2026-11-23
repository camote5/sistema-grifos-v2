import { ErrorDeApi } from '@grifo/compartido/api';
import { useSesion } from '@grifo/compartido/sesion';
import { Boton } from '@grifo/compartido/ui';
import { useState } from 'react';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { ZonaDeAviso, operar } from '../../componentes/Aviso';
import type { Aviso } from '../../componentes/Aviso';
import { SelectorDeEstacion } from '../../componentes/SelectorDeEstacion';
import { useEstacionElegida } from '../../consultas/useEstacionElegida';
import { useAccionesDeIslas, useIslas, useRamalesLibres } from '../../consultas/useIslas';
import { TarjetaDeIsla } from './TarjetaDeIsla';
import './islas.css';

const AYUDA =
  'Estructura física del grifo: cada isla tiene surtidores (S1-I1, S2-I1…), cada surtidor hasta 6 mangueras (M-1-1…), y cada manguera toma combustible de un ramal de un tanque.';

const SIN_RAMALES: never[] = [];

export function Islas() {
  const { estado } = useSesion();
  const esAdmin = estado.tipo === 'activa' && estado.usuario.rol === 'ADMIN';
  const { estacionId, listo } = useEstacionElegida();
  const consulta = useIslas(estacionId, listo);
  const libres = useRamalesLibres(estacionId, listo && esAdmin);
  const acciones = useAccionesDeIslas();
  const [aviso, setAviso] = useState<Aviso | undefined>();

  const islas = consulta.data ?? [];
  const siguiente = Math.max(0, ...islas.map((i) => i.numero ?? 0)) + 1;
  const ocupado = Object.values(acciones).some((accion) => accion.isPending);

  return (
    <div className="islas">
      <CabeceraDePagina titulo="Islas y surtidores" subtitulo={esAdmin ? AYUDA : `${AYUDA} Solo el administrador puede hacer cambios.`}>
        <SelectorDeEstacion />
      </CabeceraDePagina>
      <ZonaDeAviso aviso={aviso} />
      {esAdmin && (
        <section aria-label="Agregar isla" className="g-tarjeta islas-fila">
          <p className="islas-ayuda">
            Las islas se numeran en orden; cada una nace con sus dos terminales. Agrega una solo si la estación se amplió.
          </p>
          <Boton
            variante="primario"
            disabled={ocupado || estacionId === undefined || consulta.data === undefined}
            onClick={() =>
              estacionId !== undefined &&
              void operar(
                () => acciones.agregarIsla.mutateAsync(estacionId),
                (isla) => {
                  const n = isla.numero ?? siguiente;
                  return `Isla ${isla.codigo} agregada con las terminales ${2 * n - 1} y ${2 * n}.`;
                },
                setAviso,
              )
            }
          >
            Agregar isla {siguiente}
          </Boton>
        </section>
      )}
      {consulta.isError && (
        <div role="alert" className="panel-error">
          <p>{consulta.error instanceof ErrorDeApi ? consulta.error.detalle : 'No se pudieron cargar las islas'}</p>
          <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
        </div>
      )}
      {consulta.data === undefined ? (
        !consulta.isError && <p aria-busy="true">Cargando…</p>
      ) : islas.length === 0 ? (
        <section className="g-tarjeta">
          <p>Aún no hay islas registradas.</p>
        </section>
      ) : (
        islas.map((isla) => (
          <TarjetaDeIsla
            key={isla.id}
            isla={isla}
            esAdmin={esAdmin}
            operaciones={{ acciones, avisar: setAviso, ramales: libres.data ?? SIN_RAMALES, ocupado }}
          />
        ))
      )}
    </div>
  );
}

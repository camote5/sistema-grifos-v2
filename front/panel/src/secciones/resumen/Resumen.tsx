import { ErrorDeApi } from '@grifo/compartido/api';
import { Boton, Campo, Pastilla } from '@grifo/compartido/ui';
import { useSearchParams } from 'react-router';
import { useEstacionesEnVivo } from '../../consultas/useEstacionesEnVivo';
import type { EstacionEnVivo } from '../../consultas/useEstacionesEnVivo';
import { Indicadores } from './Indicadores';
import { IslasYCajas } from './IslasYCajas';
import { NivelesDeTanques } from './NivelesDeTanques';
import { UltimasVentas } from './UltimasVentas';
import { VentasPorMedio } from './VentasPorMedio';
import './resumen.css';

function Estacion({ estacion }: { estacion: EstacionEnVivo }) {
  return (
    <>
      <header className="resumen-estacion">
        <h2>{estacion.nombre}</h2>
        {estacion.bloqueada && (
          <>
            <Pastilla tono="rojo">Estación bloqueada</Pastilla>
            {estacion.bloqueoMotivo && <span>{estacion.bloqueoMotivo}</span>}
          </>
        )}
      </header>
      {estacion.hoy && <Indicadores hoy={estacion.hoy} />}
      <div className="resumen-columnas">
        <NivelesDeTanques tanques={estacion.tanques ?? []} />
        <VentasPorMedio porMedio={estacion.hoy?.porMedioDePago ?? {}} />
        <IslasYCajas islas={estacion.islas ?? []} cajas={estacion.cajasAbiertas ?? []} />
      </div>
      <UltimasVentas ventas={estacion.ultimasVentas ?? []} />
      <section aria-labelledby="resumen-alertas" className="resumen-seccion">
        <h3 id="resumen-alertas">Alertas</h3>
        {(estacion.alertas ?? []).length === 0 ? (
          <p>Sin alertas</p>
        ) : (
          <ul className="resumen-lista">
            {(estacion.alertas ?? []).map((alerta) => (
              <li key={alerta}>{alerta}</li>
            ))}
          </ul>
        )}
      </section>
    </>
  );
}

export function Resumen() {
  const consulta = useEstacionesEnVivo();
  const [parametros, fijarParametros] = useSearchParams();
  const estaciones = consulta.data ?? [];
  // La estación elegida vive en la URL; sin ella, o con un id desconocido, la primera.
  const elegida = estaciones.find((e) => String(e.estacionId) === parametros.get('estacion')) ?? estaciones[0];

  return (
    <div className="resumen">
      <h1>Resumen</h1>
      {consulta.isError ? (
        <div role="alert" className="resumen-error">
          <p>
            {consulta.error instanceof ErrorDeApi ? consulta.error.detalle : 'No se pudo cargar el resumen'}
          </p>
          <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
        </div>
      ) : consulta.isPending ? (
        <p aria-busy="true">Cargando…</p>
      ) : elegida === undefined ? (
        <p>No hay estaciones para mostrar</p>
      ) : (
        <>
          {estaciones.length > 1 && (
            <Campo etiqueta="Estación">
              <select
                value={String(elegida.estacionId)}
                onChange={(e) => fijarParametros({ estacion: e.target.value })}
              >
                {estaciones.map((e) => (
                  <option key={e.estacionId} value={String(e.estacionId)}>
                    {e.nombre}
                  </option>
                ))}
              </select>
            </Campo>
          )}
          <Estacion estacion={elegida} />
        </>
      )}
    </div>
  );
}

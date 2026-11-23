import { ErrorDeApi } from '@grifo/compartido/api';
import { Boton, Campo, Pastilla } from '@grifo/compartido/ui';
import { useSearchParams } from 'react-router';
import { useEstacionesEnVivo } from '../../consultas/useEstacionesEnVivo';
import { Indicadores } from './Indicadores';
import { IslasYCajas } from './IslasYCajas';
import { NivelesDeTanques } from './NivelesDeTanques';
import { UltimasVentas } from './UltimasVentas';
import { VentasPorMedio } from './VentasPorMedio';
import './resumen.css';

export function Resumen() {
  const consulta = useEstacionesEnVivo();
  const [parametros, fijarParametros] = useSearchParams();
  const estaciones = consulta.data ?? [];
  // La estación elegida vive en la URL; sin ella, o con un id desconocido, la primera.
  const elegida = estaciones.find((e) => String(e.estacionId) === parametros.get('estacion')) ?? estaciones[0];

  return (
    <div className="resumen">
      <h1>Resumen</h1>
      {consulta.isError && (
        // Con datos previos el error se suma encima: no se esconde lo último que se supo.
        <div role="alert" className="resumen-error">
          <p>{consulta.error instanceof ErrorDeApi ? consulta.error.detalle : 'No se pudo cargar el resumen'}</p>
          <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
        </div>
      )}
      {consulta.data === undefined ? (
        consulta.isPending && <p aria-busy="true">Cargando…</p>
      ) : elegida === undefined ? (
        <p>No hay estaciones para mostrar</p>
      ) : (
        <>
          {estaciones.length > 1 && (
            <Campo etiqueta="Estación">
              <select value={String(elegida.estacionId)} onChange={(e) => fijarParametros({ estacion: e.target.value })}>
                {estaciones.map((e) => (
                  <option key={e.estacionId} value={String(e.estacionId)}>
                    {e.nombre}
                  </option>
                ))}
              </select>
            </Campo>
          )}
          <header className="resumen-estacion">
            <h2>{elegida.nombre}</h2>
            {elegida.bloqueada && (
              <>
                <Pastilla tono="rojo">Estación bloqueada</Pastilla>
                {elegida.bloqueoMotivo && <span>{elegida.bloqueoMotivo}</span>}
              </>
            )}
          </header>
          {elegida.hoy && <Indicadores hoy={elegida.hoy} />}
          <div className="resumen-columnas">
            <NivelesDeTanques tanques={elegida.tanques ?? []} />
            <VentasPorMedio porMedio={elegida.hoy?.porMedioDePago ?? {}} />
            <IslasYCajas islas={elegida.islas ?? []} cajas={elegida.cajasAbiertas ?? []} />
          </div>
          <UltimasVentas ventas={elegida.ultimasVentas ?? []} />
          <section aria-labelledby="resumen-alertas" className="resumen-seccion">
            <h3 id="resumen-alertas">Alertas</h3>
            {(elegida.alertas ?? []).length === 0 ? (
              <p>Sin alertas</p>
            ) : (
              <ul className="resumen-lista">
                {/* Las alertas son textos sin id y pueden repetirse: índice + texto, la lista no se reordena. */}
                {(elegida.alertas ?? []).map((alerta, i) => (
                  <li key={`${i}-${alerta}`}>{alerta}</li>
                ))}
              </ul>
            )}
          </section>
        </>
      )}
    </div>
  );
}

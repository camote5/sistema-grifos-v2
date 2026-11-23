import { ErrorDeApi } from '@grifo/compartido/api';
import { Boton, Pastilla } from '@grifo/compartido/ui';
import { Link } from 'react-router';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { SelectorDeEstacion } from '../../componentes/SelectorDeEstacion';
import { fechaDeHoy } from '../../componentes/texto';
import { useEstacionElegida } from '../../consultas/useEstacionElegida';
import { useEstacionesEnVivo } from '../../consultas/useEstacionesEnVivo';
import { Indicadores } from './Indicadores';
import { IslasYCajas } from './IslasYCajas';
import { NivelesDeTanques } from './NivelesDeTanques';
import { UltimasVentas } from './UltimasVentas';
import { VentasPorMedio } from './VentasPorMedio';
import './resumen.css';

export function Resumen() {
  const consulta = useEstacionesEnVivo();
  const { estacionId } = useEstacionElegida();
  const estaciones = consulta.data ?? [];
  // El monitoreo trae todas las estaciones; se muestra la elegida (o la primera mientras llega la lista).
  const elegida = estaciones.find((e) => e.estacionId === estacionId) ?? estaciones[0];

  return (
    <div className="resumen">
      <CabeceraDePagina titulo="Resumen" subtitulo={`${fechaDeHoy()} · se actualiza con cada venta`}>
        <SelectorDeEstacion />
        {/* Django tenía «Cambiar precio» en el Resumen: aquí lleva a los combustibles, donde se cambia (ADMIN y DUEÑO). */}
        <Link className="g-boton g-boton--secundario resumen-precio" to={{ pathname: '/combustibles', search: '?tipo=COMBUSTIBLE' }}>
          Cambiar precio
        </Link>
      </CabeceraDePagina>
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
          <header className="resumen-estacion">
            <h2>{elegida.nombre}</h2>
            {elegida.bloqueada && (
              <>
                <Pastilla tono="rojo">Estación bloqueada</Pastilla>
                {elegida.bloqueoMotivo && <span>{elegida.bloqueoMotivo}</span>}
              </>
            )}
          </header>
          <Indicadores hoy={elegida.hoy ?? {}} alertas={elegida.alertas ?? []} />
          <div className="resumen-columnas">
            <NivelesDeTanques tanques={elegida.tanques ?? []} />
            <VentasPorMedio porMedio={elegida.hoy?.porMedioDePago ?? {}} />
          </div>
          <IslasYCajas islas={elegida.islas ?? []} cajas={elegida.cajasAbiertas ?? []} terminales={elegida.terminales ?? []} />
          <UltimasVentas ventas={elegida.ultimasVentas ?? []} />
        </>
      )}
    </div>
  );
}

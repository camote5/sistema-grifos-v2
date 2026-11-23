import { ErrorDeApi, claves } from '@grifo/compartido/api';
import { useAlRecibir, useEstadoDeConexion } from '@grifo/compartido/en-vivo';
import { Boton } from '@grifo/compartido/ui';
import { useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { useSearchParams } from 'react-router';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { SelectorDeEstacion } from '../../componentes/SelectorDeEstacion';
import { guardar } from '../../consultas/useAccionesDeComprobante';
import { useComprobantes, useComprobantesDelDia } from '../../consultas/useComprobantes';
import type { Comprobante } from '../../consultas/useComprobantes';
import { useEstacionElegida } from '../../consultas/useEstacionElegida';
import { Conteos } from './Conteos';
import { ConteosDelDia } from './ConteosDelDia';
import { Filtros } from './Filtros';
import { TablaDeComprobantes } from './TablaDeComprobantes';
import { comprobantesACsv } from './csvDelDia';
import { leerFiltros, paraConsulta } from './filtrosDeUrl';
import type { FiltrosDeLista } from './filtrosDeUrl';
import './comprobantes.css';

export function Comprobantes() {
  const [parametros, fijarParametros] = useSearchParams();
  const filtros = leerFiltros(parametros);
  // El día completo alimenta conteos, título, pie y CSV; no es la lista paginada y no la reinicia.
  const { estacionId, listo } = useEstacionElegida();
  const consultaDelDia = useComprobantesDelDia(filtros.fecha, estacionId, listo);
  const dia = consultaDelDia.data;

  function cambiar(cambio: Partial<FiltrosDeLista>) {
    fijarParametros((previos) => {
      const siguientes = new URLSearchParams(previos);
      for (const [nombre, valor] of Object.entries(cambio)) {
        if (valor === '') siguientes.delete(nombre);
        else siguientes.set(nombre, valor);
      }
      return siguientes;
    });
  }

  return (
    <div className="comprobantes">
      <CabeceraDePagina titulo="Comprobantes" subtitulo="Boletas, facturas y notas de crédito, con su estado en SUNAT">
        <SelectorDeEstacion />
        <Boton
          className="comprobantes-csv"
          disabled={dia === undefined}
          onClick={() =>
            dia &&
            guardar(new Blob([comprobantesACsv(dia)], { type: 'text/csv;charset=utf-8' }), `comprobantes-${filtros.fecha}.csv`)
          }
        >
          Descargar CSV del día
        </Boton>
      </CabeceraDePagina>
      <Filtros filtros={filtros} onCambiar={cambiar} />
      <ConteosDelDia dia={dia} fallo={consultaDelDia.isError && dia === undefined} onReintentar={() => void consultaDelDia.refetch()} />
      <Conteos estacionId={estacionId} listo={listo} />
      {/* Con otros filtros o estación cambia la clave: el contador de nuevos y la lista parten de cero. */}
      {listo && <Resultados key={JSON.stringify(paraConsulta(filtros, estacionId))} filtros={filtros} estacionId={estacionId} dia={dia} />}
    </div>
  );
}

/** Cuántos comprobantes del día pasan el estado y el tipo elegidos (contar filas; no suma montos). */
function delDiaFiltrados(dia: ReadonlyArray<Comprobante>, filtros: FiltrosDeLista): number {
  return dia.filter((c) => (filtros.estado === '' || c.estado === filtros.estado) && (filtros.tipo === '' || c.tipo === filtros.tipo))
    .length;
}

function fechaCorta(fecha: string): string {
  const [, mes, dia] = fecha.split('-');
  return `${dia}/${mes}`;
}

function Resultados({
  filtros,
  estacionId,
  dia,
}: {
  filtros: FiltrosDeLista;
  estacionId: number | undefined;
  dia: ReadonlyArray<Comprobante> | undefined;
}) {
  const consulta = useComprobantes(paraConsulta(filtros, estacionId));
  const cliente = useQueryClient();
  const conexion = useEstadoDeConexion();
  const [nuevos, setNuevos] = useState(0);
  // Los avisos solo cuentan: no cambian la lista (el servidor manda, el aviso no trae datos que usar).
  useAlRecibir(['venta', 'comprobante'], () => setNuevos((n) => n + 1));

  const filas = consulta.data?.pages.flatMap((parte) => parte.filas) ?? [];
  const busquedaPorNumero = filtros.numero !== '';

  // Vuelve a la primera parte con lo más nuevo: el usuario decide cuándo se mueve la lista.
  function mostrar() {
    setNuevos(0);
    void cliente.resetQueries({ queryKey: claves.comprobantes.lista(paraConsulta(filtros, estacionId)) });
    void cliente.invalidateQueries({ queryKey: claves.comprobantes.delDia(filtros.fecha, estacionId) });
  }
  const totalDelDia = dia === undefined || busquedaPorNumero ? undefined : delDiaFiltrados(dia, filtros);
  const titulo = busquedaPorNumero
    ? `${filas.length} ${filas.length === 1 ? 'resultado' : 'resultados'} para «${filtros.numero}»`
    : totalDelDia === undefined
      ? `Comprobantes del ${fechaCorta(filtros.fecha)}`
      : `${totalDelDia} ${totalDelDia === 1 ? 'comprobante' : 'comprobantes'} del ${fechaCorta(filtros.fecha)}`;

  return (
    <section aria-labelledby="comprobantes-lista" className="g-tarjeta comprobantes-lista">
      <div className="comprobantes-lista__cabecera">
        <h2 id="comprobantes-lista" className="g-tarjeta__titulo">
          {titulo}
        </h2>
        <div role="status" className="comprobantes-avisos">
          {conexion === 'respaldo' ? (
            <Boton onClick={mostrar}>Actualizar</Boton>
          ) : (
            nuevos > 0 && (
              <button type="button" className="comprobantes-nuevos" onClick={mostrar}>
                <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
                  <path d="M12 19V5" />
                  <path d="m5 12 7-7 7 7" />
                </svg>
                {`${nuevos} ${nuevos === 1 ? 'nuevo' : 'nuevos'} · mostrar`}
              </button>
            )
          )}
        </div>
      </div>
      {consulta.isError && (
        <div role="alert" className="comprobantes-error">
          <p>{consulta.error instanceof ErrorDeApi ? consulta.error.detalle : 'No se pudieron cargar los comprobantes'}</p>
          <Boton onClick={() => void (consulta.data ? consulta.fetchNextPage() : consulta.refetch())}>Volver a cargar</Boton>
        </div>
      )}
      {consulta.data === undefined ? (
        consulta.isPending && <p aria-busy="true">Cargando…</p>
      ) : (
        <>
          <TablaDeComprobantes filas={filas} />
          {!busquedaPorNumero && totalDelDia !== 0 && (totalDelDia !== undefined || consulta.hasNextPage) && (
            <div className="comprobantes-pie">
              <span className="comprobantes-nota">
                {totalDelDia === undefined
                  ? ''
                  : filas.length >= totalDelDia
                    ? totalDelDia === 1
                      ? 'Mostrando el comprobante'
                      : `Mostrando los ${totalDelDia} comprobantes`
                    : `Mostrando los ${filas.length} más recientes de ${totalDelDia}`}
              </span>
              {consulta.hasNextPage && (
                <Boton onClick={() => void consulta.fetchNextPage()} disabled={consulta.isFetchingNextPage}>
                  Cargar 50 anteriores
                </Boton>
              )}
            </div>
          )}
        </>
      )}
    </section>
  );
}

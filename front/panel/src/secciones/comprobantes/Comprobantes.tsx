import { ErrorDeApi, claves } from '@grifo/compartido/api';
import { useAlRecibir, useEstadoDeConexion } from '@grifo/compartido/en-vivo';
import { Boton } from '@grifo/compartido/ui';
import { useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { useSearchParams } from 'react-router';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { useComprobantes } from '../../consultas/useComprobantes';
import { Conteos } from './Conteos';
import { Filtros } from './Filtros';
import { TablaDeComprobantes } from './TablaDeComprobantes';
import { leerFiltros, paraConsulta } from './filtrosDeUrl';
import type { FiltrosDeLista } from './filtrosDeUrl';
import './comprobantes.css';

export function Comprobantes() {
  const [parametros, fijarParametros] = useSearchParams();
  const filtros = leerFiltros(parametros);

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
      <CabeceraDePagina titulo="Comprobantes" subtitulo="Boletas, facturas y notas de crédito, con su estado en SUNAT" />
      <Conteos />
      <Filtros filtros={filtros} onCambiar={cambiar} />
      {/* Con otros filtros cambia la clave: el contador de nuevos y la lista parten de cero. */}
      <Resultados key={JSON.stringify(paraConsulta(filtros))} filtros={filtros} />
    </div>
  );
}

function Resultados({ filtros }: { filtros: FiltrosDeLista }) {
  const consulta = useComprobantes(paraConsulta(filtros));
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
    void cliente.resetQueries({ queryKey: claves.comprobantes.lista(paraConsulta(filtros)) });
  }

  return (
    <section aria-labelledby="comprobantes-lista" className="comprobantes-lista">
      <h2 id="comprobantes-lista" className="g-solo-lector">
        Lista de comprobantes
      </h2>
      <div role="status" className="comprobantes-avisos">
        {conexion === 'respaldo' ? (
          <Boton onClick={mostrar}>Actualizar</Boton>
        ) : (
          nuevos > 0 && <Boton onClick={mostrar}>{`${nuevos} ${nuevos === 1 ? 'nuevo' : 'nuevos'} · mostrar`}</Boton>
        )}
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
          {!busquedaPorNumero && consulta.hasNextPage && (
            <Boton onClick={() => void consulta.fetchNextPage()} disabled={consulta.isFetchingNextPage}>
              Cargar 50 anteriores
            </Boton>
          )}
        </>
      )}
    </section>
  );
}

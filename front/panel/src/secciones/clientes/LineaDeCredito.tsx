import { ErrorDeApi } from '@grifo/compartido/api';
import { useSesion } from '@grifo/compartido/sesion';
import { Boton, Pastilla } from '@grifo/compartido/ui';
import { useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router';
import { ZonaDeAviso, mensajeDeError } from '../../componentes/Aviso';
import type { Aviso } from '../../componentes/Aviso';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { Dinero } from '../../componentes/Dinero';
import { PaginaConMensaje } from '../../componentes/SoloAdmin';
import { useCliente } from '../../consultas/useClientes';
import { useCuenta, useLinea, usePeriodos } from '../../consultas/useLinea';
import { CambioDeLinea } from './CambioDeLinea';
import { DescargaZip } from './DescargaZip';
import { Devoluciones } from './Devoluciones';
import { Pagos } from './Pagos';
import { Unidades } from './Unidades';
import { RegistrarPago } from './RegistrarPago';
import { EstadoDeCuenta } from './EstadoDeCuenta';
import { HistorialDeLinea } from './HistorialDeLinea';
import { MES, mesDe, nombreDeEstado, tonoDeLinea } from './etiquetas';
import './clientes.css';

const VOLVER = { a: '/clientes', texto: 'Volver a Clientes' };

/** `/clientes/:id/credito?mes=`: la línea de crédito de un cliente. La ven ADMIN y DUENO; cambiarla es del administrador. */
export function LineaDeCredito() {
  const { id } = useParams();
  const numero = Number(id);
  if (!Number.isInteger(numero) || numero <= 0) {
    return <PaginaConMensaje titulo="Línea de crédito" mensaje="No encontramos ese cliente" volver={VOLVER} />;
  }
  return <Pagina key={numero} id={numero} />;
}

function ErrorDeCarga({ fallo, texto, reintentar }: { fallo: unknown; texto: string; reintentar: () => void }) {
  return (
    <div role="alert" className="panel-error">
      <p>{mensajeDeError(fallo, texto)}</p>
      <Boton onClick={reintentar}>Reintentar</Boton>
    </div>
  );
}

function Pagina({ id }: { id: number }) {
  const { estado } = useSesion();
  const esAdmin = estado.tipo === 'activa' && estado.usuario.rol === 'ADMIN';
  const [parametros, fijarParametros] = useSearchParams();
  const delUrl = parametros.get('mes');
  const mesInvalido = delUrl !== null && !MES.test(delUrl);
  // Un mes mal escrito en la URL se ignora (con aviso): se pide el actual.
  const mesPedido = delUrl !== null && !mesInvalido ? delUrl : undefined;
  const [aviso, fijarAviso] = useState<Aviso | undefined>();
  // La búsqueda de la lista se conserva para volver a ella.
  const q = parametros.get('q');
  const volverA = { pathname: VOLVER.a, search: q === null || q === '' ? '' : `?${new URLSearchParams({ q })}` };

  const cliente = useCliente(id);
  const linea = useLinea(id);
  const periodos = usePeriodos(id);
  const cuenta = useCuenta(id, mesPedido);

  if (cliente.error instanceof ErrorDeApi && cliente.error.estado === 404) {
    return <PaginaConMensaje titulo="Línea de crédito" mensaje="No encontramos ese cliente" volver={VOLVER} />;
  }
  const mes = mesPedido ?? mesDe(cuenta.data?.mes) ?? '';

  return (
    <div className="clientes">
      <CabeceraDePagina
        titulo={cliente.data?.razonSocial ?? 'Línea de crédito'}
        subtitulo={
          cliente.data === undefined
            ? undefined
            : `RUC ${cliente.data.ruc} · Línea de crédito mensual: se paga hasta el día 1 del mes siguiente.`
        }
      >
        <Link className="g-boton g-boton--secundario clientes-enlace" to={volverA}>
          Volver a clientes
        </Link>
      </CabeceraDePagina>
      <ZonaDeAviso
        aviso={aviso ?? (mesInvalido ? { tipo: 'ok', texto: 'El mes debe tener la forma AAAA-MM: se muestra el mes actual.' } : undefined)}
      />
      {cliente.isError && <ErrorDeCarga fallo={cliente.error} texto="No se pudo cargar el cliente" reintentar={() => void cliente.refetch()} />}

      <div className="clientes-cabecera-de-linea">
        <section aria-labelledby="clientes-linea" className="g-tarjeta clientes-linea">
          <h2 id="clientes-linea" className="g-tarjeta__titulo">
            Estado de la línea
          </h2>
          {linea.data === undefined ? (
            linea.isError ? (
              <ErrorDeCarga fallo={linea.error} texto="No se pudo cargar la línea" reintentar={() => void linea.refetch()} />
            ) : (
              <p aria-busy="true">Cargando…</p>
            )
          ) : (
            <>
              <p className="clientes-linea__estado">
                <Pastilla tono={tonoDeLinea(linea.data.estado)}>{nombreDeEstado(linea.data.estado)}</Pastilla>
                {linea.data.motivo != null && (
                  <span className="clientes-nota">{`${linea.data.motivo}${linea.data.porSistema === true ? ' (por el sistema)' : ''}`}</span>
                )}
              </p>
              <dl className="clientes-cifras">
                <div>
                  <dt>Límite</dt>
                  <dd>
                    <Dinero valor={linea.data.limite} />
                  </dd>
                </div>
                <div>
                  <dt>Deuda</dt>
                  <dd>
                    <Dinero valor={linea.data.deuda} />
                  </dd>
                </div>
                <div>
                  <dt>Disponible</dt>
                  <dd>
                    <Dinero valor={linea.data.disponible} />
                  </dd>
                </div>
              </dl>
            </>
          )}
        </section>
        {esAdmin && linea.data !== undefined && <CambioDeLinea id={id} linea={linea.data} alAvisar={fijarAviso} />}
      </div>

      {cuenta.data === undefined ? (
        cuenta.isError ? (
          <div role="alert" className="panel-error">
            <p>{mensajeDeError(cuenta.error, 'No se pudo cargar el estado de cuenta')}</p>
            <Boton onClick={() => void cuenta.refetch()}>Reintentar</Boton>
            {mesPedido !== undefined && (
              <Link className="g-boton g-boton--secundario clientes-enlace" to={{ search: '' }}>
                Ver el mes actual
              </Link>
            )}
          </div>
        ) : (
          <p aria-busy="true">Cargando…</p>
        )
      ) : (
        // Mientras llega otro mes se ven los datos del anterior, rotulados con su mes y con el bloque ocupado.
        <div data-cuenta className={cuenta.isPlaceholderData ? 'clientes-cuenta clientes-cuenta--cargando' : 'clientes-cuenta'} aria-busy={cuenta.isPlaceholderData}>
          <EstadoDeCuenta
            cuenta={cuenta.data}
            periodos={periodos.data ?? []}
            mes={mes}
            obsoleta={cuenta.isPlaceholderData}
            alElegirMes={(elegido) =>
              fijarParametros((previos) => {
                const siguientes = new URLSearchParams(previos);
                siguientes.set('mes', elegido);
                return siguientes;
              })
            }
          />
          <Pagos clienteId={id} pagos={cuenta.data.pagos ?? []} esAdmin={esAdmin} alAvisar={fijarAviso} />
          <Devoluciones clienteId={id} devoluciones={cuenta.data.devoluciones ?? []} esAdmin={esAdmin} alAvisar={fijarAviso} />
        </div>
      )}

      <div className="clientes-cabecera-de-linea">
        {esAdmin && <RegistrarPago clienteId={id} deuda={linea.data?.deuda} alAvisar={fijarAviso} />}
        <DescargaZip clienteId={id} />
      </div>

      <Unidades clienteId={id} esAdmin={esAdmin} alAvisar={fijarAviso} />

      {linea.data !== undefined && <HistorialDeLinea historial={linea.data.historial ?? []} />}
    </div>
  );
}

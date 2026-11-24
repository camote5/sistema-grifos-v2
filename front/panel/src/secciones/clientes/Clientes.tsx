import { Boton, Campo, Pastilla, Tabla } from '@grifo/compartido/ui';
import { useState } from 'react';
import { Link, useLocation, useSearchParams } from 'react-router';
import { useSesion } from '@grifo/compartido/sesion';
import { ZonaDeAviso, mensajeDeError, useAvisoDeNavegacion } from '../../componentes/Aviso';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { Dinero } from '../../componentes/Dinero';
import { TAMANO_DE_PARTE, useClientes } from '../../consultas/useClientes';
import type { Cliente } from '../../consultas/useClientes';
import './clientes.css';

/** Clientes con crédito: los ven ADMIN y DUENO; registrar y editar es solo del administrador. */
export function Clientes() {
  const { estado } = useSesion();
  const esAdmin = estado.tipo === 'activa' && estado.usuario.rol === 'ADMIN';
  const [parametros, fijarParametros] = useSearchParams();
  const q = parametros.get('q')?.trim() ?? '';
  const { search } = useLocation();
  const [aviso] = useAvisoDeNavegacion();

  return (
    <div className="clientes">
      <CabeceraDePagina
        titulo="Clientes con crédito"
        subtitulo="Empresas que pagan a crédito. En la terminal aparecen al escribir su RUC."
      >
        {esAdmin && (
          <Link className="g-boton g-boton--primario clientes-enlace" to={{ pathname: '/clientes/nuevo', search }}>
            Nuevo cliente
          </Link>
        )}
      </CabeceraDePagina>
      <ZonaDeAviso aviso={aviso} />
      <Buscador
        q={q}
        alBuscar={(texto) =>
          fijarParametros((previos) => {
            const siguientes = new URLSearchParams(previos);
            if (texto === '') siguientes.delete('q');
            else siguientes.set('q', texto);
            return siguientes;
          })
        }
      />
      {/* Otra búsqueda es otra lista: la clave la monta de cero (primera parte, sin filas de la anterior). */}
      <Resultados key={q} q={q} esAdmin={esAdmin} search={search} />
    </div>
  );
}

function Buscador({ q, alBuscar }: { q: string; alBuscar: (texto: string) => void }) {
  const [borrador, setBorrador] = useState(q);
  const [deUrl, setDeUrl] = useState(q);
  if (deUrl !== q) {
    setDeUrl(q);
    setBorrador(q);
  }
  return (
    <search>
      <form
        className="g-tarjeta panel-periodo__filtros"
        aria-label="Buscar clientes"
        onSubmit={(evento) => {
          evento.preventDefault();
          alBuscar(borrador.trim());
        }}
      >
        <Campo etiqueta="Buscar por RUC o razón social">
          <input type="search" name="q" autoComplete="off" value={borrador} onChange={(e) => setBorrador(e.target.value)} />
        </Campo>
        <Boton type="submit" variante="primario">
          Buscar
        </Boton>
      </form>
    </search>
  );
}

function EstadoDelCliente({ cliente }: { cliente: Cliente }) {
  return (
    <span className="clientes-estado">
      <Pastilla tono={cliente.activo ? 'verde' : 'gris'}>{cliente.activo ? 'Activo' : 'Inactivo'}</Pastilla>
      {cliente.estadoLinea === 'SUSPENDIDA' && <Pastilla tono="ambar">Línea suspendida</Pastilla>}
      {cliente.estadoLinea === 'DESHABILITADA' && <Pastilla tono="rojo">Línea deshabilitada</Pastilla>}
    </span>
  );
}

function Resultados({ q, esAdmin, search }: { q: string; esAdmin: boolean; search: string }) {
  const consulta = useClientes(q);
  const filas = consulta.data?.pages.flatMap((parte) => parte.filas) ?? [];

  return (
    <section aria-label="Lista de clientes" className="g-tarjeta clientes-lista">
      {consulta.isError && (
        <div role="alert" className="panel-error">
          <p>{mensajeDeError(consulta.error, 'No se pudieron cargar los clientes')}</p>
          <Boton onClick={() => void (consulta.isFetchNextPageError ? consulta.fetchNextPage() : consulta.refetch())}>Reintentar</Boton>
        </div>
      )}
      {consulta.data === undefined ? (
        !consulta.isError && <p aria-busy="true">Cargando…</p>
      ) : (
        <>
          <Tabla
            nombre="Clientes"
            filas={filas}
            clave={(c) => c.id ?? 0}
            vacio="No hay clientes con crédito."
            columnas={[
              {
                clave: 'cliente',
                titulo: 'Cliente',
                encabezadoDeFila: true,
                celda: (c) => (
                  <>
                    <strong>{c.razonSocial}</strong>
                    {c.direccion != null && c.direccion !== '' && <span className="clientes-direccion">{c.direccion}</span>}
                  </>
                ),
              },
              { clave: 'ruc', titulo: 'RUC', celda: (c) => c.ruc },
              { clave: 'limite', titulo: 'Límite', alinear: 'fin', celda: (c) => <Dinero valor={c.limiteCredito} /> },
              { clave: 'deuda', titulo: 'Deuda', alinear: 'fin', celda: (c) => <Dinero valor={c.saldoPendiente} /> },
              { clave: 'disponible', titulo: 'Disponible', alinear: 'fin', celda: (c) => <Dinero valor={c.disponible} /> },
              { clave: 'estado', titulo: 'Estado', celda: (c) => <EstadoDelCliente cliente={c} /> },
              {
                clave: 'acciones',
                titulo: 'Acciones',
                celda: (c) => (
                  <span className="clientes-acciones">
                    <Link
                      className="g-boton g-boton--primario clientes-enlace"
                      to={{ pathname: `/clientes/${c.id}/credito`, search }}
                      aria-label={`Línea de ${c.razonSocial}`}
                    >
                      Línea
                    </Link>
                    {esAdmin && (
                      <Link
                        className="g-boton g-boton--secundario clientes-enlace"
                        to={{ pathname: `/clientes/${c.id}`, search }}
                        aria-label={`Editar ${c.razonSocial}`}
                      >
                        Editar
                      </Link>
                    )}
                  </span>
                ),
              },
            ]}
          />
          {consulta.hasNextPage && (
            <div className="clientes-pie">
              <span className="clientes-nota">{`Mostrando ${filas.length} clientes`}</span>
              <Boton onClick={() => void consulta.fetchNextPage()} disabled={consulta.isFetchingNextPage}>
                {`Cargar ${TAMANO_DE_PARTE} anteriores`}
              </Boton>
            </div>
          )}
        </>
      )}
    </section>
  );
}

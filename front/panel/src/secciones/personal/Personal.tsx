import { ErrorDeApi } from '@grifo/compartido/api';
import { useSesion } from '@grifo/compartido/sesion';
import { Boton, Campo, Pastilla, Tabla, formatoFechaHora } from '@grifo/compartido/ui';
import { useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { ZonaDeAviso, mensajeDeError, useAvisoDeNavegacion } from '../../componentes/Aviso';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { fechaCorta, periodoDeUrl, validarPeriodo } from '../../componentes/periodo';
import type { Periodo } from '../../componentes/periodo';
import { SelectorDePeriodo } from '../../componentes/SelectorDePeriodo';
import { hoyEnLima } from '../../componentes/texto';
import { guardar } from '../../consultas/guardar';
import { useCuentas, useResumenDePersonal, useTrabajadores } from '../../consultas/usePersonal';
import type { Cuenta, Trabajador } from '../../consultas/usePersonal';
import { resumenACsv } from './csv';
import { calificacion, duracion, estadoDeHoy, textoDeVencimiento, textoDelRol, tipoDeContrato } from './etiquetas';
import './personal.css';

/** La lista de personal la ven ADMIN y DUENO; todo lo demás (período, cuentas, escritura, ficha) es del ADMIN. */
export function Personal() {
  const { estado } = useSesion();
  const esAdmin = estado.tipo === 'activa' && estado.usuario.rol === 'ADMIN';
  const [parametros, fijarParametros] = useSearchParams();
  const q = parametros.get('q') ?? '';
  const hoy = hoyEnLima();
  const periodo = periodoDeUrl(parametros, hoy);
  const periodoValido = validarPeriodo(periodo) === null;
  const [aviso, fijarAviso] = useAvisoDeNavegacion();

  const trabajadores = useTrabajadores(q);
  const cuentas = useCuentas(esAdmin);
  const resumen = useResumenDePersonal(periodo.desde, periodo.hasta, esAdmin && periodoValido);
  const deHoy = useResumenDePersonal(hoy, hoy, esAdmin);

  const horas = new Map((resumen.data ?? []).map((f) => [f.trabajadorId, f]));
  const horasDeHoy = new Map((deHoy.data ?? []).map((f) => [f.trabajadorId, f]));
  const administrativos = new Set((cuentas.data ?? []).filter((c) => c.rol === 'ADMIN' && c.trabajadorId != null).map((c) => c.trabajadorId));

  // Los demás parámetros de la URL (por ejemplo la búsqueda) se conservan al cambiar de período.
  const hrefDe = (nuevo: Periodo) => {
    const siguientes = new URLSearchParams(parametros);
    siguientes.set('desde', nuevo.desde);
    siguientes.set('hasta', nuevo.hasta);
    return `?${siguientes}`;
  };

  const descargar = () => {
    if (resumen.data === undefined) return;
    guardar(
      new Blob([resumenACsv(periodo.desde, periodo.hasta, resumen.data)], { type: 'text/csv;charset=utf-8' }),
      `personal-${periodo.desde}-a-${periodo.hasta}.csv`,
    );
  };

  return (
    <div className="personal">
      <CabeceraDePagina
        titulo="Personal"
        subtitulo="Los trabajadores y sus cuentas. Un operador necesita su cuenta vinculada a su trabajador para vender."
      >
        {esAdmin && (
          <>
            <Link className="g-boton g-boton--secundario personal-enlace" to="/programacion">
              Programación
            </Link>
            <Link
              className="g-boton g-boton--secundario personal-enlace"
              to={{ pathname: '/anomalias', search: `?${new URLSearchParams({ desde: periodo.desde, hasta: periodo.hasta })}` }}
            >
              Anomalías
            </Link>
            <Boton disabled={resumen.data === undefined} onClick={descargar}>
              CSV de la quincena
            </Boton>
            <Link className="g-boton g-boton--secundario personal-enlace" to="/personal/cuentas/nueva">
              Nueva cuenta
            </Link>
            <Link className="g-boton g-boton--primario personal-enlace" to="/personal/trabajadores/nuevo">
              Nuevo trabajador
            </Link>
          </>
        )}
      </CabeceraDePagina>
      <ZonaDeAviso aviso={aviso} />
      {esAdmin && (
        <SelectorDePeriodo
          periodo={periodo}
          hoy={hoy}
          hrefDe={hrefDe}
          alFiltrar={(nuevo) => fijarParametros(new URLSearchParams(hrefDe(nuevo).slice(1)))}
        />
      )}
      <Buscador q={q} alBuscar={(texto) => {
        fijarAviso(undefined);
        fijarParametros((previos) => {
          const siguientes = new URLSearchParams(previos);
          if (texto === '') siguientes.delete('q');
          else siguientes.set('q', texto);
          return siguientes;
        });
      }} />
      {trabajadores.isError && (
        <div role="alert" className="panel-error">
          <p>{mensajeDeError(trabajadores.error, 'No se pudo cargar el personal')}</p>
          <Boton onClick={() => void trabajadores.refetch()}>Reintentar</Boton>
        </div>
      )}
      {esAdmin && periodoValido && resumen.isError && (
        // El período lo rechazó la API (por ejemplo, más de 93 días): se avisa y la lista sigue usable.
        <p role="alert" className="panel-aviso panel-aviso--error">
          {resumen.error instanceof ErrorDeApi ? resumen.error.detalle : 'No se pudieron cargar las horas del período'}
        </p>
      )}
      <section aria-label="Lista de trabajadores" className="g-tarjeta personal-lista">
        {trabajadores.data === undefined ? (
          !trabajadores.isError && <p aria-busy="true">Cargando…</p>
        ) : (
          <Tabla
            nombre="Trabajadores"
            filas={trabajadores.data}
            clave={(t) => t.id ?? 0}
            vacio="No hay trabajadores registrados."
            columnas={[
              {
                clave: 'trabajador',
                titulo: 'Trabajador',
                encabezadoDeFila: true,
                celda: (t) =>
                  esAdmin ? <Link to={`/personal/trabajadores/${t.id}/ficha`}>{t.nombreCompleto}</Link> : t.nombreCompleto,
              },
              { clave: 'dni', titulo: 'DNI', celda: (t) => t.dni },
              { clave: 'telefono', titulo: 'Teléfono', celda: (t) => t.telefono ?? '—' },
              { clave: 'ingreso', titulo: 'Ingreso', celda: (t) => (t.fechaIngreso == null ? '—' : fechaCorta(t.fechaIngreso)) },
              {
                clave: 'contrato',
                titulo: 'Contrato',
                celda: (t) => <CeldaDeContrato trabajador={t} />,
              },
              { clave: 'cuenta', titulo: 'Cuenta', celda: (t) => t.username ?? '—' },
              {
                clave: 'estado',
                titulo: 'Estado',
                celda: (t) => <Pastilla tono={t.activo ? 'verde' : 'rojo'}>{t.activo ? 'Activo' : 'De baja'}</Pastilla>,
              },
              ...(esAdmin
                ? [
                    {
                      clave: 'hoy',
                      titulo: 'Hoy',
                      celda: (t: Trabajador) => {
                        const hoyDe = estadoDeHoy(horasDeHoy.get(t.id));
                        return hoyDe === undefined ? '—' : <Pastilla tono={hoyDe.tono}>{hoyDe.texto}</Pastilla>;
                      },
                    },
                    {
                      clave: 'quincena',
                      titulo: 'Quincena · calificación',
                      celda: (t: Trabajador) => {
                        const fila = horas.get(t.id);
                        if (fila === undefined) {
                          if (!resumen.isSuccess) return '—';
                          return administrativos.has(t.id) ? 'Administrativo · sin control de horas' : 'Sin control de horas';
                        }
                        const nota = calificacion(fila.calificacion);
                        return (
                          <div className="personal-calificacion">
                            <Pastilla tono={nota.tono}>{nota.texto}</Pastilla>
                            <span className="personal-suave">
                              {`${duracion(fila.minutosTrabajados)} · ${fila.diasFaltados} faltas · ${fila.tardanzas} tardanzas`}
                            </span>
                          </div>
                        );
                      },
                    },
                    {
                      clave: 'acciones',
                      titulo: 'Acciones',
                      celda: (t: Trabajador) => (
                        <Link
                          className="g-boton g-boton--secundario personal-enlace"
                          to={`/personal/trabajadores/${t.id}`}
                          aria-label={`Editar ${t.nombreCompleto}`}
                        >
                          Editar
                        </Link>
                      ),
                    },
                  ]
                : []),
            ]}
          />
        )}
      </section>
      {esAdmin && <CuentasDeAcceso consulta={cuentas} />}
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
        aria-label="Buscar trabajadores"
        onSubmit={(evento) => {
          evento.preventDefault();
          alBuscar(borrador.trim());
        }}
      >
        <Campo etiqueta="Buscar por DNI o nombre">
          <input type="search" name="q" autoComplete="off" value={borrador} onChange={(e) => setBorrador(e.target.value)} />
        </Campo>
        <Boton type="submit" variante="primario">
          Buscar
        </Boton>
      </form>
    </search>
  );
}

function CuentasDeAcceso({ consulta }: { consulta: ReturnType<typeof useCuentas> }) {
  return (
    <section aria-labelledby="personal-cuentas" className="personal-cuentas">
      <h2 id="personal-cuentas">Cuentas de acceso</h2>
      {consulta.isError && (
        <div role="alert" className="panel-error">
          <p>{mensajeDeError(consulta.error, 'No se pudieron cargar las cuentas')}</p>
          <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
        </div>
      )}
      <div className="g-tarjeta personal-lista">
        {consulta.data === undefined ? (
          !consulta.isError && <p aria-busy="true">Cargando…</p>
        ) : (
          <Tabla
            nombre="Cuentas de acceso"
            filas={consulta.data}
            clave={(c) => c.id ?? 0}
            vacio="No hay cuentas."
            columnas={[
              {
                clave: 'usuario',
                titulo: 'Usuario',
                encabezadoDeFila: true,
                celda: (c: Cuenta) => (
                  <>
                    <strong>{c.username}</strong>
                    {c.email != null && <span className="personal-suave">{c.email}</span>}
                  </>
                ),
              },
              { clave: 'rol', titulo: 'Rol', celda: (c) => textoDelRol(c.rol) },
              { clave: 'trabajador', titulo: 'Trabajador', celda: (c) => c.trabajador ?? '—' },
              {
                clave: 'ahora',
                titulo: 'Ahora en',
                celda: (c) =>
                  c.sesion == null ? (
                    '—'
                  ) : (
                    <Pastilla tono="azul">{`Terminal ${c.sesion.terminalCodigo} desde ${formatoFechaHora(c.sesion.desde)}`}</Pastilla>
                  ),
              },
              {
                clave: 'estado',
                titulo: 'Estado',
                celda: (c) => <Pastilla tono={c.activo ? 'verde' : 'rojo'}>{c.activo ? 'Activa' : 'Desactivada'}</Pastilla>,
              },
              {
                clave: 'acciones',
                titulo: 'Acciones',
                celda: (c) => (
                  <Link
                    className="g-boton g-boton--secundario personal-enlace"
                    to={`/personal/cuentas/${c.id}`}
                    aria-label={`Editar la cuenta ${c.username}`}
                  >
                    Editar
                  </Link>
                ),
              },
            ]}
          />
        )}
      </div>
    </section>
  );
}

/** El contrato que rige hoy: el tipo y, si vence en 30 días o menos, el aviso. Lo ven el administrador y el dueño. */
function CeldaDeContrato({ trabajador }: { trabajador: Trabajador }) {
  const contrato = trabajador.contratoVigente;
  if (contrato == null) return trabajador.activo ? <Pastilla tono="rojo">Sin contrato vigente</Pastilla> : <>—</>;
  return (
    <div className="personal-calificacion">
      <span>{tipoDeContrato(contrato.tipo)}</span>
      {contrato.vencePronto && contrato.venceEnDias != null && <Pastilla tono="ambar">{textoDeVencimiento(contrato.venceEnDias)}</Pastilla>}
    </div>
  );
}

import { ErrorDeApi } from '@grifo/compartido/api';
import { Boton, Campo, Tabla, formatoFechaHora } from '@grifo/compartido/ui';
import { useEffect, useState } from 'react';
import { ZonaDeAviso, operar } from '../../componentes/Aviso';
import type { Aviso } from '../../componentes/Aviso';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { DialogoDeConfirmacion } from '../../componentes/DialogoDeConfirmacion';
import { SoloAdmin } from '../../componentes/SoloAdmin';
import { fechaOGuion, horaDeLima } from '../../componentes/texto';
import { useAccionesDeSolicitudes, useSolicitudes } from '../../consultas/useSolicitudes';
import type { CodigoDeActivacion, EquipoPendiente, IngresoPendiente } from '../../consultas/useSolicitudes';
import { useTerminales } from '../../consultas/useTerminales';
import './solicitudes.css';

type Pregunta =
  | { tipo: 'aprobar-ingreso'; ingreso: IngresoPendiente }
  | { tipo: 'rechazar-ingreso'; ingreso: IngresoPendiente }
  | { tipo: 'activar-equipo'; equipo: EquipoPendiente; terminalId: number }
  | { tipo: 'rechazar-equipo'; equipo: EquipoPendiente };

/** Ingresos de operadores y equipos que piden activarse: solo el administrador los atiende. */
export function Solicitudes() {
  return (
    <SoloAdmin
      titulo="Solicitudes de ingreso"
      mensaje="Solo el administrador puede atender las solicitudes de ingreso."
      volver={{ a: '/', texto: 'Volver al Resumen' }}
    >
      <Pagina />
    </SoloAdmin>
  );
}

function Error({ consulta, texto }: { consulta: { error: unknown; refetch: () => unknown }; texto: string }) {
  return (
    <div role="alert" className="panel-error">
      <p>{consulta.error instanceof ErrorDeApi ? consulta.error.detalle : texto}</p>
      <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
    </div>
  );
}

function Pagina() {
  const { ingresos, equipos } = useSolicitudes();
  const terminales = useTerminales(undefined);
  const acciones = useAccionesDeSolicitudes();
  const [aviso, setAviso] = useState<Aviso | undefined>();
  const [codigo, setCodigo] = useState<CodigoDeActivacion | undefined>();
  const [pregunta, setPregunta] = useState<Pregunta | undefined>();
  const [motivo, setMotivo] = useState('');
  const [elegidas, setElegidas] = useState<Record<number, string>>({});
  const [sinTerminal, setSinTerminal] = useState<number | undefined>();

  // Las terminales que pueden recibir un equipo: activas y con número, por número.
  // El código de activación no se vuelve a mostrar: al desmontar también sale de la memoria de la mutación.
  const reiniciarCodigo = acciones.aprobarEquipo.reset;
  useEffect(() => () => reiniciarCodigo(), [reiniciarCodigo]);

  const opciones = (terminales.data ?? [])
    .filter((t) => t.numero != null && t.activo !== false)
    .sort((a, b) => (a.numero ?? 0) - (b.numero ?? 0));

  const preguntar = (siguiente: Pregunta) => {
    setMotivo('');
    setPregunta(siguiente);
  };

  function aprobarEquipo(equipo: EquipoPendiente) {
    const terminalId = Number(elegidas[equipo.id ?? 0]);
    if (!Number.isInteger(terminalId) || terminalId <= 0) {
      setSinTerminal(equipo.id);
      return;
    }
    setSinTerminal(undefined);
    preguntar({ tipo: 'activar-equipo', equipo, terminalId });
  }

  const elegida = pregunta?.tipo === 'activar-equipo' ? opciones.find((t) => t.id === pregunta.terminalId) : undefined;

  async function confirmar(): Promise<void> {
    if (pregunta === undefined) return;
    switch (pregunta.tipo) {
      case 'aprobar-ingreso':
        return operar(
          () => acciones.aprobarIngreso.mutateAsync(pregunta.ingreso.sesionId ?? 0),
          (s) => `${s.nombre ?? pregunta.ingreso.nombre} ya puede trabajar en la terminal ${s.terminalCodigo ?? pregunta.ingreso.terminalCodigo}.`,
          setAviso,
        );
      case 'rechazar-ingreso':
        return operar(
          () => acciones.rechazarIngreso.mutateAsync({ sesionId: pregunta.ingreso.sesionId ?? 0, motivo: motivo.trim() }),
          `Se rechazó el ingreso de ${pregunta.ingreso.nombre}.`,
          setAviso,
        );
      case 'activar-equipo':
        return operar(
          async () => {
            const creado = await acciones.aprobarEquipo.mutateAsync({ id: pregunta.equipo.id ?? 0, terminalId: pregunta.terminalId });
            setCodigo(creado);
            return creado;
          },
          'Se aprobó el equipo: entrega el código de activación al personal.',
          setAviso,
        );
      case 'rechazar-equipo':
        return operar(
          () => acciones.rechazarEquipo.mutateAsync({ id: pregunta.equipo.id ?? 0, motivo: motivo.trim() }),
          'Se rechazó la activación del equipo.',
          setAviso,
        );
    }
  }

  const campoDeMotivo = (
    <Campo etiqueta="Motivo (opcional)" ayuda="Lo ve quien pidió el ingreso o la activación.">
      <input name="motivo" maxLength={200} autoComplete="off" value={motivo} onChange={(e) => setMotivo(e.target.value)} />
    </Campo>
  );

  return (
    <div className="solicitudes">
      <CabeceraDePagina
        titulo="Solicitudes de ingreso"
        subtitulo="Cada operador que entra a una terminal espera tu aprobación. Al aprobar entra solo; al rechazar, su terminal vuelve al inicio y le muestra el motivo."
      />
      <ZonaDeAviso aviso={aviso} />

      <section className="solicitudes-seccion">
        <h2>Ingresos por aprobar</h2>
        {ingresos.isError && <Error consulta={ingresos} texto="No se pudieron cargar los ingresos por aprobar" />}
        {ingresos.data === undefined ? (
          !ingresos.isError && <p aria-busy="true">Cargando…</p>
        ) : (
          <Tabla
              nombre="Ingresos por aprobar"
              filas={ingresos.data}
              clave={(s) => s.sesionId ?? 0}
              vacio="No hay ingresos por aprobar."
              columnas={[
                { clave: 'operador', titulo: 'Operador', encabezadoDeFila: true, celda: (s) => s.nombre },
                { clave: 'terminal', titulo: 'Terminal', celda: (s) => `${s.terminalCodigo} · ${s.terminalNombre} · ${s.estacionCodigo}` },
                { clave: 'isla', titulo: 'Isla', celda: (s) => s.islaCodigo ?? 'Oficina' },
                { clave: 'desde', titulo: 'Espera desde', celda: (s) => formatoFechaHora(s.desde) },
                {
                  clave: 'acciones',
                  titulo: 'Acciones',
                  celda: (s) => (
                    <span className="solicitudes-acciones">
                      <Boton variante="primario" aria-label={`Aprobar el ingreso de ${s.nombre}`} onClick={() => preguntar({ tipo: 'aprobar-ingreso', ingreso: s })}>
                        Aprobar
                      </Boton>
                      <Boton variante="peligro" aria-label={`Rechazar el ingreso de ${s.nombre}`} onClick={() => preguntar({ tipo: 'rechazar-ingreso', ingreso: s })}>
                        Rechazar
                      </Boton>
                    </span>
                  ),
                },
              ]}
            />
        )}
      </section>

      {codigo !== undefined && (
        <section role="status" aria-label="Código de activación" className="g-tarjeta solicitudes-codigo">
          <h2>
            Código de activación: <span className="solicitudes-codigo__valor">{codigo.codigo}</span>
          </h2>
          <p>
            Entrégalo al personal del equipo para la terminal {codigo.terminalCodigo} ({codigo.terminalNombre}, isla {codigo.islaCodigo ?? '—'}). Vence
            el {fechaOGuion(codigo.venceEn)}, sirve una sola vez y solo en ese equipo; no se vuelve a mostrar.
            {codigo.reemplaza && ' El equipo que estaba en esa terminal dejará de servir cuando se use el código.'}
          </p>
          <Boton
            onClick={() => {
              setCodigo(undefined);
              acciones.aprobarEquipo.reset();
            }}
          >
            Ocultar el código
          </Boton>
        </section>
      )}

      <section className="solicitudes-seccion">
        <h2>Equipos que piden activarse</h2>
        {equipos.isError && <Error consulta={equipos} texto="No se pudieron cargar los equipos" />}
        {equipos.data === undefined ? (
          !equipos.isError && <p aria-busy="true">Cargando…</p>
        ) : (
          <Tabla
              nombre="Equipos que piden activarse"
              filas={equipos.data}
              clave={(e) => e.id ?? 0}
              vacio="Ningún equipo pide activarse."
              columnas={[
                { clave: 'numero', titulo: 'N.º', encabezadoDeFila: true, celda: (e) => `N.º ${e.id}` },
                { clave: 'equipo', titulo: 'Equipo', celda: (e) => e.referencia },
                { clave: 'hora', titulo: 'Pidió a las', celda: (e) => (e.creadaEn == null ? '—' : horaDeLima(e.creadaEn)) },
                {
                  clave: 'terminal',
                  titulo: 'Asignar terminal',
                  celda: (e) => (
                    <span className="solicitudes-asignar">
                      <select
                        aria-label={`Terminal para ${e.referencia}`}
                        value={elegidas[e.id ?? 0] ?? ''}
                        onChange={(ev) => {
                          setElegidas((previas) => ({ ...previas, [e.id ?? 0]: ev.target.value }));
                          setSinTerminal(undefined);
                        }}
                      >
                        <option value="">— Elige la terminal —</option>
                        {opciones.map((t) => (
                          <option key={t.id} value={String(t.id)}>
                            {`${t.codigo} · ${t.nombre} · ${t.estacionCodigo}${t.activada ? ' (reemplaza al equipo actual)' : ''}`}
                          </option>
                        ))}
                      </select>
                      {sinTerminal === e.id && (
                        <span role="alert" className="g-campo__error">
                          Elige la terminal del equipo.
                        </span>
                      )}
                    </span>
                  ),
                },
                {
                  clave: 'acciones',
                  titulo: 'Acciones',
                  celda: (e) => (
                    <span className="solicitudes-acciones">
                      <Boton variante="primario" aria-label={`Aprobar el equipo ${e.referencia}`} onClick={() => aprobarEquipo(e)}>
                        Aprobar
                      </Boton>
                      <Boton variante="peligro" aria-label={`Rechazar el equipo ${e.referencia}`} onClick={() => preguntar({ tipo: 'rechazar-equipo', equipo: e })}>
                        Rechazar
                      </Boton>
                    </span>
                  ),
                },
              ]}
            />
        )}
      </section>

      <DialogoDeConfirmacion
        abierto={pregunta !== undefined}
        titulo={
          pregunta?.tipo === 'aprobar-ingreso'
            ? 'Aprobar ingreso'
            : pregunta?.tipo === 'rechazar-ingreso'
              ? 'Rechazar ingreso'
              : pregunta?.tipo === 'activar-equipo'
                ? 'Activar equipo'
                : 'Rechazar equipo'
        }
        confirmar={
          pregunta?.tipo === 'aprobar-ingreso' ? 'Sí, aprobar' : pregunta?.tipo === 'activar-equipo' ? 'Sí, activar' : 'Sí, rechazar'
        }
        variante={pregunta?.tipo === 'aprobar-ingreso' || pregunta?.tipo === 'activar-equipo' ? 'primario' : 'peligro'}
        onCerrar={() => setPregunta(undefined)}
        onConfirmar={confirmar}
      >
        {pregunta?.tipo === 'aprobar-ingreso' && (
          <p>
            ¿Aprobar el ingreso de {pregunta.ingreso.nombre} a la terminal {pregunta.ingreso.terminalCodigo}? Entra a trabajar ahora mismo.
          </p>
        )}
        {pregunta?.tipo === 'rechazar-ingreso' && (
          <>
            <p>
              ¿Rechazar el ingreso de {pregunta.ingreso.nombre}? Su terminal vuelve al inicio y le muestra el motivo.
            </p>
            {campoDeMotivo}
          </>
        )}
        {pregunta?.tipo === 'activar-equipo' && (
          <p>
            ¿Activar «{pregunta.equipo.referencia}» como la terminal {elegida?.codigo}?
            {elegida?.activada === true && ' El equipo que está en esa terminal dejará de servir cuando se use el código.'} Verás el código una sola vez.
          </p>
        )}
        {pregunta?.tipo === 'rechazar-equipo' && (
          <>
            <p>¿Rechazar la activación de «{pregunta.equipo.referencia}»? El equipo no podrá usar esa solicitud.</p>
            {campoDeMotivo}
          </>
        )}
      </DialogoDeConfirmacion>
    </div>
  );
}

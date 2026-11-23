import { ErrorDeApi } from '@grifo/compartido/api';
import { useSesion } from '@grifo/compartido/sesion';
import { Boton, Campo, Pastilla, Tabla } from '@grifo/compartido/ui';
import { useState } from 'react';
import { Link, useLocation, useParams, useSearchParams } from 'react-router';
import { ZonaDeAviso, mensajeDeError, operar } from '../../componentes/Aviso';
import type { Aviso } from '../../componentes/Aviso';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { DialogoDeConfirmacion } from '../../componentes/DialogoDeConfirmacion';
import { esFechaValida } from '../../componentes/periodo';
import { fechaOGuion } from '../../componentes/texto';
import {
  useAccionesDeTerminal,
  useEquiposDeTerminal,
  useSesionesDeTerminal,
  useTerminal,
} from '../../consultas/useTerminales';
import type { DatosDeTerminal, EquipoDeTerminal, SesionDeTerminal } from '../../consultas/useTerminales';
import { EstadoDeTerminal } from './EstadoDeTerminal';
import './terminales.css';

const MOTIVOS_DE_FIN: Record<string, string> = {
  SALIDA: 'Salió',
  CERRADA_ADMIN: 'Cerrada por el administrador',
  VENCIDA: 'Venció',
  RECHAZADA: 'Ingreso rechazado',
};

function Volver() {
  const { search } = useLocation();
  const estacion = new URLSearchParams(search).get('estacion');
  return (
    <Link
      className="g-boton g-boton--secundario terminales-volver"
      to={{ pathname: '/terminales', search: estacion === null ? '' : `?${new URLSearchParams({ estacion })}` }}
    >
      Volver a Terminales
    </Link>
  );
}

function Pagina({ titulo, mensaje }: { titulo: string; mensaje: string }) {
  return (
    <div className="terminales">
      <CabeceraDePagina titulo={titulo} />
      <section className="g-tarjeta terminales-bloque">
        <p>{mensaje}</p>
        <Volver />
      </section>
    </div>
  );
}

/** `/terminales/:id?desde=&hasta=`: quién trabaja, el equipo y su historial. El administrador actúa; el dueño solo consulta. */
export function Terminal() {
  const { id } = useParams();
  const numero = Number(id);
  if (id === undefined || !Number.isInteger(numero) || numero <= 0) {
    return <Pagina titulo="Terminal" mensaje="No encontramos esa terminal" />;
  }
  return <DetalleDeTerminal id={numero} />;
}

function DetalleDeTerminal({ id }: { id: number }) {
  const consulta = useTerminal(id);
  if (consulta.data === undefined) {
    if (consulta.error instanceof ErrorDeApi && consulta.error.estado === 404) {
      return <Pagina titulo="Terminal" mensaje="No encontramos esa terminal" />;
    }
    return (
      <div className="terminales">
        <CabeceraDePagina titulo="Terminal" />
        {consulta.isError ? (
          <div role="alert" className="panel-error">
            <p>{mensajeDeError(consulta.error, 'No se pudo cargar la terminal')}</p>
            <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
            <Volver />
          </div>
        ) : (
          <p aria-busy="true">Cargando…</p>
        )}
      </div>
    );
  }
  return <Contenido terminal={consulta.data} id={id} refrescar={async () => (await consulta.refetch()).data} />;
}

/** Lo que se preguntó: «sacar» guarda al operador que se vio al abrir, para no cerrar la sesión de otro. */
type Pregunta = { tipo: 'sacar'; sesionId: number; nombre: string } | { tipo: 'desvincular' } | { tipo: 'desactivar' };

function Contenido({ terminal, id, refrescar }: { terminal: DatosDeTerminal; id: number; refrescar: () => Promise<DatosDeTerminal | undefined> }) {
  const { estado } = useSesion();
  const esAdmin = estado.tipo === 'activa' && estado.usuario.rol === 'ADMIN';
  const [aviso, setAviso] = useState<Aviso | undefined>();
  const [pregunta, setPregunta] = useState<Pregunta | undefined>();
  const acciones = useAccionesDeTerminal();
  const equipos = useEquiposDeTerminal(id);
  const ocupante = terminal.ocupante;
  const vinculado = equipos.data?.find((e) => e.estado === 'VINCULADO');
  const activa = terminal.activo !== false;
  const codigo = terminal.codigo ?? '';

  return (
    <div className="terminales">
      <CabeceraDePagina
        titulo={`Terminal ${codigo}`}
        subtitulo={
          <>
            {terminal.nombre} · Isla {terminal.islaCodigo ?? '—'} · Estación {terminal.estacionCodigo} <EstadoDeTerminal terminal={terminal} />
          </>
        }
      >
        <Volver />
        {esAdmin && (
          <Boton
            variante={activa ? 'peligro' : 'secundario'}
            disabled={acciones.cambiarEstado.isPending}
            onClick={() =>
              activa
                ? setPregunta({ tipo: 'desactivar' })
                : void operar(
                    () => acciones.cambiarEstado.mutateAsync({ terminal, activo: true }),
                    `La terminal ${codigo} quedó activa.`,
                    setAviso,
                  )
            }
          >
            {activa ? 'Desactivar' : 'Activar'}
          </Boton>
        )}
      </CabeceraDePagina>
      <ZonaDeAviso aviso={aviso} />

      <div className="terminales-resumen">
        <section className="g-tarjeta terminales-bloque" aria-label="Ahora trabajando">
          <span className="terminales-suave">Ahora trabajando</span>
          {ocupante == null ? (
            <strong>Nadie</strong>
          ) : (
            <>
              <p>
                <strong>{ocupante.nombre}</strong> <span className="terminales-suave">desde {fechaOGuion(ocupante.desde)}</span>
                {ocupante.pendiente && (
                  <>
                    {' '}
                    <Pastilla tono="ambar">Por aprobar</Pastilla>
                  </>
                )}
              </p>
              {esAdmin && <Boton onClick={() => setPregunta({ tipo: 'sacar', sesionId: ocupante.sesionId ?? 0, nombre: ocupante.nombre ?? '' })}>Sacar al operador</Boton>}
            </>
          )}
        </section>
        <section className="g-tarjeta terminales-bloque" aria-label="Equipo vinculado">
          <span className="terminales-suave">Equipo vinculado</span>
          {terminal.activada ? (
            <>
              <p>
                <strong>{vinculado?.referencia ?? 'Equipo activado'}</strong>{' '}
                <span className="terminales-suave">desde {fechaOGuion(terminal.activadaEn)}</span>
              </p>
              {esAdmin && (
                <Boton variante="peligro" onClick={() => setPregunta({ tipo: 'desvincular' })}>
                  Desvincular equipo
                </Boton>
              )}
            </>
          ) : (
            <p>
              <strong>Ninguno</strong> <span className="terminales-suave">· se activa con una solicitud de equipo</span>
            </p>
          )}
        </section>
      </div>

      <section className="terminales-seccion" aria-labelledby="terminal-equipos">
        <h2 id="terminal-equipos">Equipos que tuvo</h2>
        <TablaDeEquipos consulta={equipos} />
      </section>

      <Sesiones id={id} />

      <DialogoDeConfirmacion
        abierto={pregunta?.tipo === 'sacar'}
        titulo="Sacar al operador"
        confirmar="Sí, sacar al operador"
        variante="peligro"
        onCerrar={() => setPregunta(undefined)}
        onConfirmar={async () => {
          if (pregunta?.tipo !== 'sacar') return;
          // Se vuelve a pedir la terminal: si ya no es el operador que se vio al abrir, no se cierra la sesión de otro.
          const actual = (await refrescar())?.ocupante;
          if (actual?.sesionId !== pregunta.sesionId) {
            setAviso({
              tipo: 'error',
              texto: actual == null ? 'Ya no hay nadie en esta terminal; no se cerró ninguna sesión.' : `Ahora trabaja ${actual.nombre} en esta terminal; no se cerró ninguna sesión.`,
            });
            return;
          }
          await operar(() => acciones.cerrarSesion.mutateAsync(pregunta.sesionId), 'Se cerró la sesión del operador en esta terminal.', setAviso);
        }}
      >
        <p>
          ¿Sacar a {pregunta?.tipo === 'sacar' ? pregunta.nombre : ''} de la terminal {codigo}? Su sesión se cierra ahora mismo y tendrá que volver a ingresar.
        </p>
      </DialogoDeConfirmacion>
      <DialogoDeConfirmacion
        abierto={pregunta?.tipo === 'desactivar'}
        titulo="Desactivar terminal"
        confirmar="Sí, desactivar"
        variante="peligro"
        onCerrar={() => setPregunta(undefined)}
        onConfirmar={() =>
          operar(() => acciones.cambiarEstado.mutateAsync({ terminal, activo: false }), `La terminal ${codigo} quedó inactiva.`, setAviso)
        }
      >
        <p>
          ¿Desactivar la terminal {codigo}? Se cierran las sesiones abiertas en ella y no se podrá usar hasta activarla de nuevo.
          {ocupante != null && ` ${consecuenciaParaElOcupante(ocupante)}`}
        </p>
      </DialogoDeConfirmacion>
      <DialogoDeConfirmacion
        abierto={pregunta?.tipo === 'desvincular'}
        titulo="Desvincular equipo"
        confirmar="Sí, desvincular"
        variante="peligro"
        onCerrar={() => setPregunta(undefined)}
        onConfirmar={() =>
          operar(
            () => acciones.desvincular.mutateAsync(id),
            'Se desvinculó el equipo. La terminal queda sin activar hasta que apruebes otro equipo.',
            setAviso,
          )
        }
      >
        <p>
          ¿Desvincular el equipo de la terminal {codigo}? Su navegador ya no podrá entrar y se cerrará la sesión abierta.
          {ocupante != null && ` ${consecuenciaParaElOcupante(ocupante)}`}
        </p>
      </DialogoDeConfirmacion>
    </div>
  );
}

/** Qué le pasa a quien está en la terminal: si ya trabaja, sale; si solo espera aprobación, su ingreso se cancela. */
function consecuenciaParaElOcupante(ocupante: NonNullable<DatosDeTerminal['ocupante']>): string {
  return ocupante.pendiente
    ? `${ocupante.nombre} espera la aprobación de su ingreso: se cancela.`
    : `${ocupante.nombre} está trabajando ahora y saldrá de la terminal.`;
}

function TablaDeEquipos({ consulta }: { consulta: ReturnType<typeof useEquiposDeTerminal> }) {
  if (consulta.isError) {
    return (
      <div role="alert" className="panel-error">
        <p>{mensajeDeError(consulta.error, 'No se pudieron cargar los equipos')}</p>
        <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
      </div>
    );
  }
  if (consulta.data === undefined) return <p aria-busy="true">Cargando…</p>;
  return (
    <Tabla
      nombre="Equipos que tuvo la terminal"
      filas={consulta.data}
      clave={(e) => e.solicitudId ?? 0}
      vacio="Ningún equipo se activó con una solicitud en esta terminal."
      columnas={[
        { clave: 'equipo', titulo: 'Equipo', encabezadoDeFila: true, celda: (e) => e.referencia },
        { clave: 'estado', titulo: 'Estado', celda: (e) => <EstadoDeEquipo equipo={e} /> },
        {
          clave: 'aprobado',
          titulo: 'Aprobado',
          celda: (e) => (
            <>
              {fechaOGuion(e.aprobadaEn)}
              {e.aprobadaPor != null && <span className="terminales-suave"> por {e.aprobadaPor}</span>}
            </>
          ),
        },
        { clave: 'activado', titulo: 'Activado', celda: (e) => fechaOGuion(e.activadaEn) },
        {
          clave: 'desvinculado',
          titulo: 'Desvinculado',
          celda: (e) =>
            e.desvinculadoEn == null ? (
              '—'
            ) : (
              <>
                {fechaOGuion(e.desvinculadoEn)}
                {e.desvinculadoPor != null && <span className="terminales-suave"> por {e.desvinculadoPor}</span>}
              </>
            ),
        },
      ]}
    />
  );
}

function EstadoDeEquipo({ equipo }: { equipo: EquipoDeTerminal }) {
  if (equipo.estado === 'VINCULADO') return <Pastilla tono="verde">Vinculado</Pastilla>;
  if (equipo.estado === 'DESVINCULADO') return <Pastilla tono="rojo">Desvinculado</Pastilla>;
  return <Pastilla tono="gris">Reemplazado</Pastilla>;
}

function EstadoDeSesion({ sesion }: { sesion: SesionDeTerminal }) {
  if (sesion.estado === 'PENDIENTE' && sesion.fin == null) return <Pastilla tono="ambar">Espera aprobación</Pastilla>;
  if (sesion.vigente) return <Pastilla tono="verde">Trabajando</Pastilla>;
  if (sesion.estado === 'RECHAZADA') {
    return (
      <>
        <Pastilla tono="rojo">Rechazado</Pastilla>
        {sesion.motivoRechazo != null && sesion.motivoRechazo !== '' && <span className="terminales-suave"> {sesion.motivoRechazo}</span>}
      </>
    );
  }
  if (sesion.fin != null) return <Pastilla tono="gris">{MOTIVOS_DE_FIN[sesion.motivoFin ?? ''] ?? sesion.motivoFin ?? 'Terminó'}</Pastilla>;
  return <Pastilla tono="gris">Abierta, sin renovar</Pastilla>;
}

/** Inicios de sesión con «Desde/Hasta» en la URL; sin fechas la API da los últimos 7 días y admite hasta 31 a la vez. */
function Sesiones({ id }: { id: number }) {
  const [parametros, fijarParametros] = useSearchParams();
  const desde = parametros.get('desde');
  const hasta = parametros.get('hasta');
  const fechaDesde = esFechaValida(desde) ? desde : undefined;
  const fechaHasta = esFechaValida(hasta) ? hasta : undefined;
  const consulta = useSesionesDeTerminal(id, fechaDesde, fechaHasta);

  return (
    <section className="terminales-seccion" aria-labelledby="terminal-sesiones">
      <h2 id="terminal-sesiones">Inicios de sesión</h2>
      <search>
        {/* Sin estado propio: al cambiar la URL la `key` recrea los campos con lo aplicado. */}
        <form
          key={`${fechaDesde ?? ''}|${fechaHasta ?? ''}`}
          className="g-tarjeta terminales-periodo"
          aria-label="Período de los inicios de sesión"
          onSubmit={(evento) => {
            evento.preventDefault();
            const datos = new FormData(evento.currentTarget);
            fijarParametros((previos) => {
              const siguientes = new URLSearchParams(previos);
              for (const campo of ['desde', 'hasta']) {
                const valor = datos.get(campo);
                if (typeof valor === 'string' && valor !== '') siguientes.set(campo, valor);
                else siguientes.delete(campo);
              }
              return siguientes;
            });
          }}
        >
          <Campo etiqueta="Desde">
            <input type="date" name="desde" defaultValue={fechaDesde ?? ''} />
          </Campo>
          <Campo etiqueta="Hasta">
            <input type="date" name="hasta" defaultValue={fechaHasta ?? ''} />
          </Campo>
          <Boton type="submit" variante="primario">
            Ver
          </Boton>
          <span className="terminales-suave">Sin fechas: los últimos 7 días. Hasta 31 días a la vez.</span>
        </form>
      </search>
      {consulta.isError ? (
        <div role="alert" className="panel-error">
          <p>{mensajeDeError(consulta.error, 'No se pudieron cargar los inicios de sesión')}</p>
        </div>
      ) : consulta.data === undefined ? (
        <p aria-busy="true">Cargando…</p>
      ) : (
        <Tabla
          nombre="Inicios de sesión en la terminal"
          filas={consulta.data}
          clave={(s) => s.id ?? 0}
          vacio="Nadie inició sesión en esta terminal en esas fechas."
          columnas={[
            {
              clave: 'operador',
              titulo: 'Operador',
              encabezadoDeFila: true,
              celda: (s) => (
                <>
                  {s.nombre} <span className="terminales-suave">{s.username}</span>
                </>
              ),
            },
            { clave: 'inicio', titulo: 'Inicio', celda: (s) => fechaOGuion(s.inicio) },
            { clave: 'fin', titulo: 'Fin', celda: (s) => fechaOGuion(s.fin) },
            { clave: 'estado', titulo: 'Estado', celda: (s) => <EstadoDeSesion sesion={s} /> },
          ]}
        />
      )}
    </section>
  );
}

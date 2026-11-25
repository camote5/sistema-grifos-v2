import { ErrorDeApi, exigir } from '@grifo/compartido/api';
import { Boton, Campo } from '@grifo/compartido/ui';
import { useQueryClient } from '@tanstack/react-query';
import { useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { Navigate, useNavigate, useSearchParams } from 'react-router';
import { clienteApi } from '../../consultas/cliente';
import { useAvisoDeNavegacion } from '../../componentes/useAvisoDeNavegacion';
import { CLAVE_EQUIPO, useEquipo } from '../../consultas/useEquipo';

const HORA = new Intl.DateTimeFormat('es-PE', { hour: '2-digit', minute: '2-digit', hour12: false, timeZone: 'America/Lima' });

/** «14:35» (hora de Lima) a partir del instante que manda la API; sin fecha válida, nada. */
function horaDe(instante: string | null): string | null {
  if (instante === null) return null;
  const fecha = new Date(instante);
  return Number.isNaN(fecha.getTime()) ? null : HORA.format(fecha);
}

function mensajeDe(causa: unknown): string {
  return causa instanceof ErrorDeApi ? causa.detalle : 'No se pudo conectar; inténtalo de nuevo';
}

/**
 * Activación del equipo (backend.md 4.1): el equipo pide la activación con una referencia, el administrador la
 * aprueba en «Solicitudes de ingreso» y le da un código que se escribe aquí. El secreto de la solicitud y la
 * credencial del equipo viajan en cookies HttpOnly: esta pantalla nunca los ve. El número de solicitud va en
 * la URL para sobrevivir a una recarga.
 */
export function Activacion() {
  const equipo = useEquipo();
  const [avisoDeNavegacion] = useAvisoDeNavegacion();
  const [parametros] = useSearchParams();
  const navegar = useNavigate();
  const consultas = useQueryClient();
  const [enviando, setEnviando] = useState(false);
  // Objeto nuevo en cada fallo: así el foco vuelve al campo aunque el mensaje se repita.
  const [error, setError] = useState<{ texto: string } | null>(null);
  const campo = useRef<HTMLInputElement>(null);

  // Equipo ya activado (200): no hay nada que activar.
  if (equipo.isSuccess) return <Navigate to="/" replace />;

  // Equipo desvinculado o desactivado: el mensaje de la API llega por la navegación (desde el ingreso) o de la
  // propia consulta (si se abrió esta pantalla directamente).
  const desvinculado =
    avisoDeNavegacion ?? (equipo.error instanceof ErrorDeApi && equipo.error.estado === 403 ? equipo.error.detalle : undefined);
  const solicitud = parametros.get('solicitud');
  const solicitudId = solicitud !== null && /^\d+$/.test(solicitud) ? Number(solicitud) : null;
  const vence = horaDe(parametros.get('vence'));

  const fallar = (texto: string) => {
    setError({ texto });
    queueMicrotask(() => campo.current?.focus());
  };

  async function pedir(evento: FormEvent<HTMLFormElement>) {
    evento.preventDefault();
    const referencia = String(new FormData(evento.currentTarget).get('referencia') ?? '').trim();
    if (referencia === '') {
      fallar('Escribe una referencia del equipo');
      return;
    }
    setEnviando(true);
    setError(null);
    try {
      const creada = exigir(await clienteApi().POST('/api/v1/activacion/solicitudes', { body: { referencia } }));
      const destino = new URLSearchParams({ solicitud: String(creada.solicitudId ?? '') });
      if (creada.venceEn) destino.set('vence', creada.venceEn);
      void navegar(`/activar?${destino.toString()}`);
    } catch (causa) {
      fallar(mensajeDe(causa));
    } finally {
      setEnviando(false);
    }
  }

  async function activar(evento: FormEvent<HTMLFormElement>) {
    evento.preventDefault();
    const codigo = String(new FormData(evento.currentTarget).get('codigo') ?? '').trim();
    if (codigo === '') {
      fallar('Escribe el código de activación');
      return;
    }
    setEnviando(true);
    setError(null);
    try {
      exigir(await clienteApi().POST('/api/v1/activacion/canje', { body: { solicitudId: solicitudId ?? 0, codigo } }));
      // La credencial quedó en su cookie: se vuelve a pedir el equipo y, con él, se pasa al ingreso.
      await consultas.invalidateQueries({ queryKey: CLAVE_EQUIPO });
      void navegar('/', { replace: true });
    } catch (causa) {
      fallar(mensajeDe(causa));
    } finally {
      setEnviando(false);
    }
  }

  return (
    <main className="t-activacion">
      <div className="t-activacion__marca">
        <svg width="28" height="28" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
          <path d="M4 21V5a2 2 0 0 1 2-2h7a2 2 0 0 1 2 2v16" />
          <path d="M3 21h13" />
          <path d="M6 8h7" />
          <path d="M15 9l3 2v6a1.5 1.5 0 0 0 3 0V8l-3-3" />
        </svg>
        <strong>GRIFO</strong>
      </div>
      <h1 className="t-activacion__titulo">Activar este equipo</h1>
      {desvinculado !== undefined && (
        <p role="alert" className="t-error t-activacion__aviso">
          {desvinculado}
        </p>
      )}

      {solicitudId === null ? (
        <form className="g-tarjeta t-activacion__tarjeta" onSubmit={(e) => void pedir(e)} noValidate>
          <p className="t-activacion__texto">
            {desvinculado === undefined
              ? 'Este equipo todavía no está activado. Escribe cómo reconocerlo y el administrador recibirá el pedido.'
              : 'Este equipo dejó de estar activado. Escribe cómo reconocerlo para pedir una activación nueva.'}
          </p>
          <fieldset disabled={enviando} className="t-activacion__campos">
            <Campo etiqueta="Referencia del equipo" ayuda="Por ejemplo, «Tablet isla 3»." {...(error !== null && { error: error.texto })}>
              <input ref={campo} name="referencia" type="text" maxLength={50} autoComplete="off" autoCapitalize="sentences" />
            </Campo>
            <Boton type="submit" variante="primario" className="t-activacion__enviar">
              Pedir activación
            </Boton>
          </fieldset>
        </form>
      ) : (
        <form className="g-tarjeta t-activacion__tarjeta" onSubmit={(e) => void activar(e)} noValidate>
          <p className="t-activacion__solicitud">Solicitud N.º {solicitudId}</p>
          {vence !== null && <p className="t-activacion__vence">vence a las {vence}</p>}
          <p className="t-activacion__texto">Pide al administrador que la apruebe en Solicitudes de ingreso y te dé el código.</p>
          <fieldset disabled={enviando} className="t-activacion__campos">
            <Campo etiqueta="Código de activación" {...(error !== null && { error: error.texto })}>
              <input ref={campo} name="codigo" type="text" maxLength={20} autoComplete="off" autoCapitalize="characters" spellCheck={false} />
            </Campo>
            <Boton type="submit" variante="primario" className="t-activacion__enviar">
              Activar
            </Boton>
            <Boton
              onClick={() => {
                setError(null);
                void navegar('/activar');
              }}
            >
              Pedir otra activación
            </Boton>
          </fieldset>
        </form>
      )}
    </main>
  );
}

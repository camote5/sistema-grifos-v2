import { ErrorDeApi } from '@grifo/compartido/api';
import { useEffect, useState } from 'react';
import { useLocation, useNavigate } from 'react-router';

export type Aviso = { tipo: 'ok' | 'error'; texto: string };

/** El `detalle` de la API tal cual (409, 422…); sin él, el texto por defecto. */
export function mensajeDeError(error: unknown, porDefecto: string): string {
  return error instanceof ErrorDeApi ? error.detalle : porDefecto;
}

/**
 * Ejecuta una acción de escritura y deja su resultado como aviso: el éxito (texto fijo o calculado con
 * la respuesta) o el motivo del rechazo de la API. Nunca rechaza.
 */
export async function operar<T>(
  accion: () => Promise<T>,
  exito: string | ((respuesta: T) => string),
  avisar: (aviso: Aviso) => void,
): Promise<void> {
  try {
    const respuesta = await accion();
    avisar({ tipo: 'ok', texto: typeof exito === 'function' ? exito(respuesta) : exito });
  } catch (error) {
    avisar({ tipo: 'error', texto: mensajeDeError(error, 'No se pudo completar la operación; inténtalo de nuevo') });
  }
}

/** El aviso con el que se llegó a una página (por ejemplo tras guardar en el formulario anterior); solo se acepta texto. */
export function avisoDeNavegacion(estado: unknown): Aviso | undefined {
  const texto = typeof estado === 'object' && estado !== null ? (estado as { aviso?: unknown }).aviso : undefined;
  return typeof texto === 'string' ? { tipo: 'ok', texto } : undefined;
}

/**
 * El aviso con el que se llegó a la página, guardado en estado local; en cuanto se muestra se borra del
 * historial del navegador (`replace`), para que no reaparezca al recargar ni al volver. Devuelve también
 * el cambio de aviso para los de la propia página.
 */
export function useAvisoDeNavegacion(): [Aviso | undefined, (aviso: Aviso | undefined) => void] {
  const ubicacion = useLocation();
  const navegar = useNavigate();
  const [aviso, fijar] = useState<Aviso | undefined>(() => avisoDeNavegacion(ubicacion.state));
  const llego = avisoDeNavegacion(ubicacion.state) !== undefined;
  useEffect(() => {
    if (llego) navegar({ pathname: ubicacion.pathname, search: ubicacion.search, hash: ubicacion.hash }, { replace: true, state: null });
  }, [llego, navegar, ubicacion.pathname, ubicacion.search, ubicacion.hash]);
  return [aviso, fijar];
}

/** Zona de avisos de la página: el éxito se anuncia con `status` (siempre presente) y el error con `alert`. */
export function ZonaDeAviso({ aviso }: { aviso: Aviso | undefined }) {
  return (
    <>
      <div role="status" className="panel-aviso">
        {aviso?.tipo === 'ok' && <p>{aviso.texto}</p>}
      </div>
      {aviso?.tipo === 'error' && (
        <p role="alert" className="panel-aviso panel-aviso--error">
          {aviso.texto}
        </p>
      )}
    </>
  );
}

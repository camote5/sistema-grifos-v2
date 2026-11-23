import { ErrorDeApi } from '@grifo/compartido/api';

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

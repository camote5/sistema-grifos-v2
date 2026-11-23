import createClient from 'openapi-fetch';
import type { paths } from './esquema';

/** Lo que el cliente necesita de la sesión; la implementación vive en `compartido/sesion`. */
export type FuenteDeToken = {
  token(): Promise<string | null>;
  /** `rechazado` es el token exacto que llevaba la petición rechazada (null si no llevaba). */
  renovarTrasRechazo(rechazado: string | null): Promise<string | null>;
};

export type OpcionesCliente = { base?: string; fetch?: typeof fetch };

const PREFIJO_AUTH = '/api/v1/auth/';

function conCabeceras(peticion: Request, token: string | null): Request {
  const cabeceras = new Headers(peticion.headers);
  cabeceras.set('X-Grifo-Cliente', 'navegador');
  if (token) cabeceras.set('Authorization', `Bearer ${token}`);
  else cabeceras.delete('Authorization');
  return new Request(peticion, { headers: cabeceras });
}

/**
 * El `fetch` con sesión: marca cada petición como del navegador, agrega el token y, ante un 401 fuera de
 * `/api/v1/auth/`, renueva la sesión una sola vez y repite la petición con el token nuevo. Lo usan el
 * cliente tipado y las llamadas a servicios que no están en el OpenAPI de Spring (el asistente de IA).
 */
export function crearFetchConSesion(sesion: FuenteDeToken, opciones: Pick<OpcionesCliente, 'fetch'> = {}) {
  const enviar = (peticion: Request) => (opciones.fetch ?? globalThis.fetch)(peticion);

  return async (entrada: Request): Promise<Response> => {
    // La copia se hace antes de enviar: el cuerpo de una Request solo se puede leer una vez.
    const copia = entrada.clone();
    const enviado = await sesion.token();
    const respuesta = await enviar(conCabeceras(entrada, enviado));
    if (respuesta.status !== 401 || new URL(entrada.url, 'http://local').pathname.startsWith(PREFIJO_AUTH)) {
      return respuesta;
    }
    const nuevo = await sesion.renovarTrasRechazo(enviado);
    if (!nuevo) return respuesta;
    return enviar(conCabeceras(copia, nuevo));
  };
}

/** Cliente tipado de la API, con el `fetch` con sesión. */
export function crearClienteApi(sesion: FuenteDeToken, opciones: OpcionesCliente = {}) {
  return createClient<paths>({ baseUrl: opciones.base ?? '', fetch: crearFetchConSesion(sesion, opciones) });
}

/** Cursor de la siguiente página de una lista (cabecera `X-Siguiente`), o null si no hay más. */
export function leerSiguiente(respuesta: Response): string | null {
  return respuesta.headers.get('X-Siguiente');
}

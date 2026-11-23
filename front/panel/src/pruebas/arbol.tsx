import type { ReactElement } from 'react';
import { render } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { App } from '../App';
import { createMemoryRouter } from 'react-router';
import { crearRaiz } from '../raiz';
import { crearRutas } from '../rutas';
import { servidor } from './preparar';

export const BASE = 'http://api.prueba';
export const ANA = { id: 1, username: 'ana', nombre: 'Ana Quispe', rol: 'ADMIN', activo: true };

export function respuestaDeToken(rol = 'ADMIN') {
  return HttpResponse.json({
    token: 'token-1',
    tipo: 'Bearer',
    expiraEnSegundos: 900,
    usuario: { ...ANA, rol },
    terminal: null,
  });
}

/** Catálogo de estaciones (`GET /estaciones`); por defecto una sola, sin selector. */
export function catalogoDeEstaciones(lista: Array<{ id: number; nombre: string }> = [{ id: 1, nombre: 'Grifo Central' }]) {
  servidor.use(http.get(`${BASE}/api/v1/estaciones`, () => HttpResponse.json(lista)));
}

/** Monitoreo vacío: las pruebas que llegan al Resumen sin interesarse en él no dejan una petición sin manejador. */
export function estacionesVacias() {
  catalogoDeEstaciones([]);
  servidor.use(http.get(`${BASE}/api/v1/monitoreo/estaciones`, () => HttpResponse.json([])));
}

/** Manejadores comunes: sin cookie de sesión y canal en vivo caído (en jsdom no hay EventSource). */
export function sinSesion() {
  estacionesVacias();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => new HttpResponse(null, { status: 401 })),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
  );
}

/** Monta el panel completo (App) en una ruta inicial, con enrutador de memoria. */
export function montar(ruta: string, envoltura: (hijo: ReactElement) => ReactElement = (hijo) => hijo, estado?: unknown) {
  const { pathname, search } = new URL(ruta, 'http://panel.prueba');
  const entrada = estado === undefined ? ruta : { pathname, search, state: estado };
  const enrutador = createMemoryRouter(crearRutas(), { initialEntries: [entrada] });
  render(envoltura(<App raiz={crearRaiz({ base: BASE, enrutador })} />));
  return enrutador;
}

/** EventSource falso: las pruebas lo instalan con `vi.stubGlobal('EventSource', FuenteFalsa)` y emiten eventos a mano. */
export class FuenteFalsa {
  static todas: FuenteFalsa[] = [];
  oyentes = new Map<string, Array<() => void>>();
  constructor(public url: string) {
    FuenteFalsa.todas.push(this);
  }
  addEventListener(nombre: string, fn: () => void) {
    this.oyentes.set(nombre, [...(this.oyentes.get(nombre) ?? []), fn]);
  }
  close() {}
  emitir(nombre: string) {
    this.oyentes.get(nombre)?.forEach((fn) => fn());
  }
}

import { render } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { App } from '../App';
import { createMemoryRouter } from 'react-router';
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

/** Manejadores comunes: sin cookie de sesión y canal en vivo caído (en jsdom no hay EventSource). */
export function sinSesion() {
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => new HttpResponse(null, { status: 401 })),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
  );
}

/** Monta el panel completo (App) en una ruta inicial, con enrutador de memoria. */
export function montar(ruta: string) {
  const enrutador = createMemoryRouter(crearRutas(), { initialEntries: [ruta] });
  render(<App base={BASE} enrutador={enrutador} />);
  return enrutador;
}

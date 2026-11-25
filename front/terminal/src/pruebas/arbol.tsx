import { render } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { createMemoryRouter } from 'react-router';
import { App } from '../App';
import { crearRaiz } from '../raiz';
import { crearRutas } from '../rutas';
import { servidor } from './preparar';

export const BASE = 'http://api.prueba';

/** Monta la terminal completa (App) en una ruta inicial, con enrutador de memoria. */
export function montar(ruta: string) {
  const enrutador = createMemoryRouter(crearRutas(), { initialEntries: [ruta] });
  const raiz = crearRaiz({ base: BASE, enrutador });
  render(<App raiz={raiz} />);
  return { enrutador, raiz };
}

/** Un equipo que aún no se activó: la API no reconoce credencial (400 sin cookie). */
export function equipoSinActivar() {
  servidor.use(
    http.post(`${BASE}/api/v1/auth/terminal/equipo`, () =>
      HttpResponse.json({ title: 'Datos inválidos', status: 400, detail: 'Revisa los campos marcados', errores: { terminal: 'La credencial de la terminal es obligatoria' } }, { status: 400 }),
    ),
  );
}

/** Sin sesión que restaurar (no hay cookie de renovación). */
export function sinSesion() {
  servidor.use(http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => new HttpResponse(null, { status: 401 })));
}

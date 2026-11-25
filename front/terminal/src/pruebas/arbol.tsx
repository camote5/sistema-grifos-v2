import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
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

export const EQUIPO = {
  terminalId: 3,
  codigo: 'T-03',
  nombre: 'Tablet isla 3',
  islaCodigo: 'I-03',
  estacionCodigo: 'E01',
  estacionNombre: 'Estación principal',
  mangueras: [1, 2, 3, 4],
  turno: { nombre: 'Noche', horaInicio: '22:00:00', horaFin: '06:00:00' },
};

export const OPERADORES = [
  { usuarioId: 7, nombre: 'Rosa Paz' },
  { usuarioId: 8, nombre: 'Luis Vega' },
];

export const ROSA = { id: 7, username: 'rosa', nombre: 'Rosa Paz', rol: 'OPERADOR', activo: true };
export const TERMINAL = { id: 3, codigo: 'T-03', nombre: 'Tablet isla 3', estacionCodigo: 'E01', islaCodigo: 'I-03', sesionId: 55 };

/** La respuesta de ingreso de un operador: aprobado de entrada (`ACTIVA`) o a la espera (`PENDIENTE`). */
export function respuestaDeOperador(estado: 'ACTIVA' | 'PENDIENTE', token = 'token-1') {
  return HttpResponse.json({
    token,
    tipo: 'Bearer',
    expiraEnSegundos: estado === 'PENDIENTE' ? 28_800 : 900,
    usuario: ROSA,
    terminal: { ...TERMINAL, estado },
  });
}

/** Un equipo ya activado, con dos operadores con PIN. */
export function equipoActivado() {
  servidor.use(
    http.post(`${BASE}/api/v1/auth/terminal/equipo`, () => HttpResponse.json(EQUIPO)),
    http.post(`${BASE}/api/v1/auth/terminal/operadores`, () => HttpResponse.json(OPERADORES)),
  );
}

/** Elige a Rosa y escribe su PIN con el teclado en pantalla; deja el botón «Ingresar» sin pulsar. */
export async function escribirPin(pin: string, nombre = 'Rosa Paz') {
  const usuaria = userEvent.setup();
  await usuaria.click(await screen.findByRole('button', { name: new RegExp(nombre) }));
  for (const digito of pin) await usuaria.click(screen.getByRole('button', { name: digito }));
  return usuaria;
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

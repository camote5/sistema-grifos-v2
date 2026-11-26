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

/** Un combustible del panel con sus mangueras (precio como número JSON, como lo manda la API). */
function combustible(productoId: number, codigo: string, nombre: string, unidad: string, precio: number, mangueras: Array<[number, number, string]>, nombreCorto = nombre) {
  return {
    productoId,
    codigo,
    nombre,
    nombreCorto,
    unidad,
    precio,
    mangueras: mangueras.map(([mangueraId, numero, surtidor]) => ({ mangueraId, numero, surtidor, codigo: `M-${numero}-3` })),
  };
}

/** Lo que la API cuenta de la caja: el total NO es la suma de los medios a propósito, para probar que la terminal no suma. */
export const RESUMEN_DE_CAJA = {
  ventas: 37,
  anuladas: 1,
  total: 2845.6,
  porMedioDePago: { EFECTIVO: 1520, TARJETA: 905.6, BILLETERA: 420 },
  efectivoEsperado: 1620,
};

export const CAJA = {
  id: 128,
  estado: 'ABIERTA',
  abiertoEn: '2026-11-24T06:00:00-05:00',
  montoInicial: 100,
  efectivoEsperado: 1620,
  resumen: RESUMEN_DE_CAJA,
};

/** El panel de la terminal T-03 con la caja abierta y cuatro combustibles. */
export const PANEL = {
  terminal: { ...TERMINAL, estacionId: 1, islaId: 3, estado: 'ACTIVA' },
  operador: { usuarioId: 7, username: 'rosa', nombre: 'Rosa Paz', rol: 'OPERADOR' },
  turno: EQUIPO.turno,
  estacionBloqueada: false,
  caja: CAJA,
  combustibles: [
    combustible(1, 'GLP', 'GLP', 'GAL', 7, [[31, 3, 'S2']]),
    combustible(2, 'REG', 'Gasohol Regular', 'GAL', 20.9, [[11, 1, 'S1'], [15, 5, 'S2']], 'Regular'),
    combustible(3, 'PRE', 'Premium', 'GAL', 24, [[12, 2, 'S1'], [16, 6, 'S2']]),
    combustible(4, 'GNV', 'GNV', 'M3', 2, [[41, 4, 'S2']]),
  ],
  surtidores: [],
  actualizadoEn: '2026-11-24T10:44:00-05:00',
};

/** El panel de la terminal que pide la venta. */
export function panelDeTerminal(panel: object = PANEL) {
  servidor.use(http.get(`${BASE}/api/v1/terminales/actual`, () => HttpResponse.json(panel)));
}

/** La jornada del operador: 3 h 42 min 10 s trabajados de un turno Mañana (06:00 a 14:00) a las 09:44:10. */
export const JORNADA = {
  id: 90,
  turno: 'Mañana',
  programada: true,
  programadoInicio: '2026-11-24T06:00:00-05:00',
  programadoFin: '2026-11-24T14:00:00-05:00',
  entrada: '2026-11-24T06:02:00-05:00',
  minutosTardanza: 0,
  minutosTrabajados: 222,
  segundosTrabajados: 13_330,
  ahora: '2026-11-24T09:44:10-05:00',
};

/** La jornada que pide la cabecera (`GET /jornadas/actual`); `null` es el 404 de quien no tiene una. */
export function jornadaActual(jornada: object | null = JORNADA) {
  servidor.use(
    http.get(`${BASE}/api/v1/jornadas/actual`, () =>
      jornada === null ? HttpResponse.json({ title: 'No encontrado', status: 404, detail: 'No tienes una jornada abierta' }, { status: 404 }) : HttpResponse.json(jornada),
    ),
  );
}

/** Una sesión aprobada que se restaura sola, el aviso en vivo caído (respaldo) y el panel dado. */
export function ventaLista(panel: object = PANEL) {
  equipoActivado();
  jornadaActual();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeOperador('ACTIVA')),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.get(`${BASE}/api/v1/ventas`, () => HttpResponse.json([])),
  );
  panelDeTerminal(panel);
}

export const RUC_CON_LINEA = '20131312955';

/** Lo que responde `GET /clientes/documento/{numero}` para un RUC con línea de crédito; `cambios` ajusta la línea o las unidades. */
export function documentoConLinea(cambios: Record<string, unknown> = {}) {
  return {
    tipoDocumento: 'RUC',
    numero: RUC_CON_LINEA,
    valido: true,
    nombre: 'Transportes Andes SAC',
    direccion: 'Av. Los Andes 123',
    fuente: 'CLIENTE',
    clienteCreditoId: 9,
    creditoDisponible: 1500.5,
    verificacion: 'VERIFICADO',
    lineaEstado: 'ACTIVA',
    unidades: [
      { id: 21, placa: 'ABC-123', descripcion: 'Camión' },
      { id: 22, placa: 'XYZ-987', descripcion: 'Camioneta' },
    ],
    ...cambios,
  };
}

/** Lo que cotiza la API para una venta por importe: 100.00 a S/ 20.90 son 4.785 gal. */
export function cotizacionDe(mangueraId: number, importe: number, galones: number, producto = 'Regular', precio = 20.9) {
  return {
    items: [{ mangueraId, productoId: 2, producto, unidad: 'GAL', precio, galones, importe }],
    total: importe,
  };
}

/** El panel de la terminal sin caja abierta. */
export const SIN_CAJA_PRUEBA = { ...PANEL, caja: null };

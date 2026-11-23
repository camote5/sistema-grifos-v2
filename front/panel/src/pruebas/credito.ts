import { http, HttpResponse } from 'msw';
import { BASE, catalogoDeEstaciones, estacionesVacias, respuestaDeToken } from './arbol';
import { servidor } from './preparar';

// Datos y servidor de pruebas de la línea de crédito del cliente 1 (LineaDeCredito, Pagos, Documentos, Unidades).

export const CLIENTE = {
  id: 1,
  ruc: '20100000001',
  razonSocial: 'Transportes 1 SAC',
  direccion: 'Av. Lima 1',
  limiteCredito: 5000,
  saldoPendiente: 1250.5,
  disponible: 3749.5,
  activo: true,
  estadoLinea: 'ACTIVA',
};

export function linea(sobrescribir: Record<string, unknown> = {}) {
  return {
    limite: 5000,
    deuda: 1250.5,
    disponible: 3749.5,
    estado: 'ACTIVA',
    porSistema: false,
    desde: '2026-10-01T10:00:00-05:00',
    historial: [
      {
        estadoAnterior: 'ACTIVA',
        estadoNuevo: 'SUSPENDIDA',
        motivo: 'Vencida la cuota de octubre',
        porSistema: true,
        usuarioId: null,
        en: '2026-11-02T08:30:00-05:00',
      },
      { limiteAnterior: 3000, limiteNuevo: 5000, motivo: 'Ampliación pedida por la empresa', porSistema: false, usuarioId: 1, en: '2026-10-05T09:00:00-05:00' },
    ],
    ...sobrescribir,
  };
}

export const PERIODOS = [
  { mes: '2026-11-01', cargado: 2000, pagado: 749.5, pendiente: 1250.5, estado: 'PARCIAL' },
  { mes: '2026-10-01', cargado: 900, pagado: 900, pendiente: 0, estado: 'PAGADO' },
];

export function cuenta(mes: string, sobrescribir: Record<string, unknown> = {}) {
  return {
    mes: `${mes}-01`,
    estado: mes === '2026-10' ? 'PAGADO' : 'PARCIAL',
    cargado: mes === '2026-10' ? 900 : 2000,
    pagado: mes === '2026-10' ? 900 : 749.5,
    pendiente: mes === '2026-10' ? 0 : 1250.5,
    deudaTotal: 1250.5,
    disponible: 3749.5,
    cargos: [
      {
        ventaId: 11,
        fechaHora: '2026-11-10T15:05:00-05:00',
        comprobante: 'F001-123',
        estadoSunat: 'ACEPTADO',
        placa: 'ABC-123',
        kilometraje: 45200,
        combustibles: 'Gasohol 90',
        monto: 150,
        anulada: false,
      },
      { ventaId: 12, fechaHora: '2026-11-11T09:00:00-05:00', comprobante: 'F001-124', estadoSunat: 'PENDIENTE', monto: 80.25, anulada: true },
    ],
    pagos: [],
    devoluciones: [],
    ...sobrescribir,
  };
}

export type Envio = { metodo: string; ruta: string; cuerpo: unknown };

/**
 * Lo que el servidor de pruebas sabe de la línea del cliente 1. `cuenta` reemplaza lo que responde
 * `GET /cuenta` (por ejemplo con pagos o devoluciones); `pedidos` cuenta lo que se pidió.
 */
export function preparar(
  rol = 'ADMIN',
  opciones: { linea?: ReturnType<typeof linea>; cuenta?: Record<string, unknown>; unidades?: unknown[]; productos?: unknown[] } = {},
) {
  const envios: Envio[] = [];
  const pedidos = { cuentas: [] as Array<string | null>, lineas: 0 };
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.get(`${BASE}/api/v1/clientes/1`, () => HttpResponse.json(CLIENTE)),
    http.get(`${BASE}/api/v1/clientes/1/linea`, () => {
      pedidos.lineas += 1;
      return HttpResponse.json(opciones.linea ?? linea());
    }),
    http.get(`${BASE}/api/v1/clientes/1/periodos`, () => HttpResponse.json(PERIODOS)),
    http.get(`${BASE}/api/v1/clientes/1/cuenta`, ({ request }) => {
      const mes = new URL(request.url).searchParams.get('mes');
      pedidos.cuentas.push(mes);
      return HttpResponse.json(cuenta(mes ?? '2026-11', opciones.cuenta));
    }),
    http.get(`${BASE}/api/v1/clientes/1/unidades`, () => HttpResponse.json(opciones.unidades ?? [])),
    http.get(`${BASE}/api/v1/productos`, () => HttpResponse.json(opciones.productos ?? [])),
  );
  return { envios, pedidos };
}

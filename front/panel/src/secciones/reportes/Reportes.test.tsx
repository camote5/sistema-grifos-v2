import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';
import { validarClave } from './SelectorDePeriodo';

// Dinero y volúmenes como números JSON, igual que la API real.
function reporte(tipo = 'DIARIO', clave = '2026-11-22', sobrescribir: Record<string, unknown> = {}) {
  return {
    periodo: { tipo, clave, desde: '2026-11-22', hasta: '2026-11-22', estacionId: 1, estacionCodigo: 'EST-1' },
    ventas: {
      cantidad: 42,
      anuladas: 1,
      total: 1024.8,
      gravada: 868.47,
      igv: 156.33,
      porMedioDePago: { EFECTIVO: 800.3, TARJETA: 224.5 },
      porComprobante: { BOLETA: 900, FACTURA: 124.8 },
    },
    comparacion: { periodoAnterior: '2026-11-21', ventasAnterior: 40, totalAnterior: 900, galonesAnterior: 200, variacionTotal: 13.9, variacionGalones: -1.5 },
    combustible: {
      galones: 245.7,
      porProducto: [
        { codigo: 'D', nombre: 'Diésel B5', galones: 210.5, importe: 900.3, unidad: 'GAL' },
        { codigo: 'GNV', nombre: 'GNV', galones: 35.2, importe: 124.5, unidad: 'M3' },
      ],
      porManguera: [],
      volumenes: [
        { unidad: 'GAL', cantidad: 210.5 },
        { unidad: 'M3', cantidad: 35.2 },
      ],
    },
    operadores: [{ operador: 'lperez', nombre: 'Luis Pérez', ventas: 42, total: 1024.8, galones: 210.5, terminales: ['T1', 'T2'], volumenes: [{ unidad: 'GAL', cantidad: 210.5 }] }],
    cajas: { cerradas: 1, abiertas: 1, diferenciaTotal: -2, cierres: [{ cajaId: 7, operador: 'lperez', fecha: '2026-11-22', turno: 'Mañana', esperado: 400, contado: 398, diferencia: -2 }] },
    inventario: [
      { tanqueId: 1, tanque: 'T-01', producto: 'Diésel B5', stockGal: 4785, nivel: 'NORMAL', mermaCalculada: true, medidoGal: 4780, mermaGal: 5, mermaPorcentaje: 0.1 },
      { tanqueId: 2, tanque: 'T-02', producto: 'Gasohol 90', stockGal: 900, nivel: 'BAJO', mermaCalculada: false },
    ],
    comprobantes: {
      porEstado: { ACEPTADO: 40, RECHAZADO: 1, PENDIENTE: 0 },
      notasDeCredito: 1,
      totalAnulado: 82.5,
      rechazados: [{ numero: 'B001-9', tipo: '03', total: 10, mensaje: 'RUC inválido' }],
    },
    ...sobrescribir,
  };
}

const SIN_VENTAS = reporte('DIARIO', '2026-11-22', {
  ventas: { cantidad: 0, anuladas: 0, total: 0, gravada: 0, igv: 0, porMedioDePago: {}, porComprobante: {} },
  comparacion: { periodoAnterior: '2026-11-21', ventasAnterior: 0, totalAnterior: 0, galonesAnterior: 0 },
  combustible: { galones: 0, porProducto: [], porManguera: [], volumenes: [] },
  operadores: [],
  cajas: { cerradas: 0, abiertas: 0, diferenciaTotal: 0, cierres: [] },
  inventario: [],
  comprobantes: { porEstado: {}, notasDeCredito: 0, totalAnulado: 0, rechazados: [] },
});

type Pedido = { ruta: string; parametros: URLSearchParams };

/** Sesión del rol dado; cada tipo de reporte responde con su cuerpo y se registra cada petición. */
function preparar(cuerpos: Record<string, () => Response> = {}) {
  const pedidos: Pedido[] = [];
  estacionesVacias();
  catalogoDeEstaciones([
    { id: 1, nombre: 'Grifo Central' },
    { id: 2, nombre: 'Grifo Norte' },
  ]);
  const manejador = (tipo: 'diario' | 'semanal' | 'mensual', claveDefecto: string) =>
    http.get(`${BASE}/api/v1/reportes/${tipo}`, ({ request }) => {
      const parametros = new URL(request.url).searchParams;
      pedidos.push({ ruta: tipo, parametros });
      const clave = parametros.get(tipo === 'diario' ? 'fecha' : tipo === 'semanal' ? 'semana' : 'mes') ?? claveDefecto;
      return cuerpos[tipo]?.() ?? HttpResponse.json(reporte(tipo.toUpperCase(), clave));
    });
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken('DUENO')),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    manejador('diario', '2026-11-22'),
    manejador('semanal', '2026-W47'),
    manejador('mensual', '2026-11'),
  );
  return pedidos;
}

describe('Reportes', () => {
  beforeEach(() => fingirPantalla(true));
  afterEach(() => vi.unstubAllGlobals());

  it('por defecto pide el reporte diario de la estacion y muestra las secciones', async () => {
    const pedidos = preparar();
    montar('/reportes');
    expect(await screen.findByRole('heading', { level: 1, name: 'Reportes' })).toBeInTheDocument();
    await screen.findByRole('heading', { level: 2, name: 'Ventas' });

    expect(pedidos[0]!.ruta).toBe('diario');
    expect(pedidos[0]!.parametros.get('estacionId')).toBe('1');
    expect(pedidos[0]!.parametros.get('fecha')).toBeNull();
    expect(screen.getByRole('link', { name: 'Diario' })).toHaveAttribute('aria-current', 'page');

    for (const titulo of ['Ventas', 'Comparación con el período anterior', 'Combustible', 'Inventario', 'Operadores', 'Cajas', 'Comprobantes']) {
      expect(screen.getByRole('heading', { level: 2, name: titulo })).toBeInTheDocument();
    }
    // Sin sumas en el front: cada cifra es la que mandó la API.
    expect(within(screen.getByRole('table', { name: 'Ventas por medio de pago' })).getByText('S/ 800.30')).toBeInTheDocument();
    expect(screen.getAllByText('S/ 1,024.80').length).toBeGreaterThan(0);
    expect(within(screen.getByRole('table', { name: 'Combustible por producto' })).getByText('35.20 m³')).toBeInTheDocument();
    expect(within(screen.getByRole('table', { name: 'Cierres de caja' })).getByText('Faltan S/ 2.00')).toBeInTheDocument();
    expect(within(screen.getByRole('table', { name: 'Inventario por tanque' })).getByText('5.000 gal (0.1 %)')).toBeInTheDocument();
    expect(screen.getByText('RUC inválido', { exact: false })).toBeInTheDocument();
    expect(screen.getByText('Aceptado: 40')).toBeInTheDocument();
    expect(screen.queryByText('Pendiente: 0')).not.toBeInTheDocument();
  });

  it('los indicadores usan «Faltan/Sobran S/ x», la variación 0 va sin flecha y las flechas son decorativas', async () => {
    preparar();
    montar('/reportes');
    await screen.findByRole('heading', { level: 2, name: 'Ventas' });
    const indicadores = screen.getByRole('region', { name: 'Indicadores del reporte' });
    expect(within(indicadores).getByText('Faltan S/ 2.00')).toBeInTheDocument();
    const flecha = within(indicadores).getByText('▲');
    expect(flecha).toHaveAttribute('aria-hidden', 'true');
    expect(within(indicadores).getByText('+13.9 %', { exact: false })).toBeInTheDocument();
  });

  it('una variación de 0 dice «0 %» sin flecha', async () => {
    preparar({ diario: () => HttpResponse.json(reporte('DIARIO', '2026-11-22', { comparacion: { periodoAnterior: '2026-11-21', ventasAnterior: 40, variacionTotal: 0, variacionGalones: 0 } })) });
    montar('/reportes');
    await screen.findByRole('heading', { level: 2, name: 'Ventas' });
    const indicadores = screen.getByRole('region', { name: 'Indicadores del reporte' });
    expect(within(indicadores).getByText('0 %')).toBeInTheDocument();
    expect(screen.queryByText('▲')).not.toBeInTheDocument();
    expect(screen.queryByText('▼')).not.toBeInTheDocument();
  });

  it('el formato de la semana y del mes es ayuda visible del campo, no solo placeholder', async () => {
    preparar();
    montar('/reportes?tipo=semanal');
    await screen.findByRole('heading', { level: 2, name: 'Ventas' });
    expect(screen.getByLabelText('Semana')).toHaveAccessibleDescription('Formato AAAA-Www, por ejemplo 2026-W47');
    await userEvent.setup().click(screen.getByRole('link', { name: 'Mensual' }));
    expect(await screen.findByLabelText('Mes')).toHaveAccessibleDescription('Formato AAAA-MM, por ejemplo 2026-11');
  });

  it('la raiz de Reportes tiene su propio estilo, sin la clase «cajas» de otra seccion', async () => {
    preparar();
    montar('/reportes');
    const titulo = await screen.findByRole('heading', { level: 1, name: 'Reportes' });
    const raiz = titulo.closest('.reportes');
    expect(raiz).not.toBeNull();
    expect(raiz).not.toHaveClass('cajas');
  });

  it('cambiar a «Mensual» pide /mensual y pone ?tipo=mensual', async () => {
    const pedidos = preparar();
    const enrutador = montar('/reportes');
    await screen.findByRole('heading', { level: 2, name: 'Ventas' });
    await userEvent.setup().click(screen.getByRole('link', { name: 'Mensual' }));

    await waitFor(() => expect(pedidos.some((p) => p.ruta === 'mensual')).toBe(true));
    expect(new URLSearchParams(enrutador.state.location.search).get('tipo')).toBe('mensual');
    expect(screen.getByRole('link', { name: 'Mensual' })).toHaveAttribute('aria-current', 'page');
    expect(screen.getByLabelText('Mes')).toHaveValue('2026-11');
  });

  it('filtrar con otra semana la pone en la URL y pide /semanal?semana=', async () => {
    const pedidos = preparar();
    const enrutador = montar('/reportes?tipo=semanal&clave=2026-W46');
    await waitFor(() => expect(pedidos.some((p) => p.parametros.get('semana') === '2026-W46')).toBe(true));
    const usuario = userEvent.setup();
    const campo = screen.getByLabelText('Semana');
    await usuario.clear(campo);
    await usuario.type(campo, '2026-W40');
    await usuario.click(screen.getByRole('button', { name: 'Filtrar' }));
    await waitFor(() => expect(pedidos.some((p) => p.parametros.get('semana') === '2026-W40')).toBe(true));
    expect(new URLSearchParams(enrutador.state.location.search).get('clave')).toBe('2026-W40');
  });

  it('validarClave: vacia vale (periodo actual) y un formato incorrecto dice como escribirlo', () => {
    expect(validarClave('mensual', '')).toBeNull();
    expect(validarClave('mensual', '2026-10')).toBeNull();
    expect(validarClave('mensual', 'octubre')).toBe('Escribe el mes como 2026-11');
    expect(validarClave('semanal', '2026-47')).toBe('Escribe la semana como 2026-W47');
    expect(validarClave('semanal', '2026-W47')).toBeNull();
    expect(validarClave('diario', '22/11/2026')).toBe('Escribe la fecha como 2026-11-22');
    expect(validarClave('diario', '2026-11-22')).toBeNull();
  });

  it('«Todas las estaciones» no manda estacionId', async () => {
    const pedidos = preparar();
    montar('/reportes?alcance=todas');
    await waitFor(() => expect(pedidos).toHaveLength(1));
    expect(pedidos[0]!.parametros.has('estacionId')).toBe(false);
    expect(screen.getByLabelText('Alcance')).toHaveValue('todas');
  });

  it('un 422 de clave invalida muestra el mensaje de la API y deja los controles usables', async () => {
    preparar({ diario: () => HttpResponse.json({ title: 'Unprocessable', detail: 'La fecha no es válida: 2026-13-45' }, { status: 422 }) });
    montar('/reportes?clave=2026-13-45');
    expect(await screen.findByRole('alert')).toHaveTextContent('La fecha no es válida: 2026-13-45');
    expect(screen.getByRole('link', { name: 'Semanal' })).toBeInTheDocument();
    expect(screen.getByLabelText('Fecha')).toBeEnabled();
    expect(screen.getByRole('button', { name: 'Filtrar' })).toBeEnabled();
    expect(screen.queryByRole('heading', { level: 2, name: 'Ventas' })).not.toBeInTheDocument();
  });

  it('un reporte sin ventas muestra S/ 0.00 y «Sin datos» en las tablas vacias', async () => {
    preparar({ diario: () => HttpResponse.json(SIN_VENTAS) });
    montar('/reportes');
    await screen.findByRole('heading', { level: 2, name: 'Ventas' });
    expect(screen.getAllByText('S/ 0.00').length).toBeGreaterThan(0);
    for (const nombre of ['Combustible por producto', 'Operadores', 'Cierres de caja', 'Inventario por tanque']) {
      expect(within(screen.getByRole('table', { name: nombre })).getByText('Sin datos')).toBeInTheDocument();
    }
    expect(screen.getByText('Sin ventas en 2026-11-21')).toBeInTheDocument();
  });

  it('«Descargar CSV» baja reporte-<tipo>-<clave>.csv con BOM y las filas del reporte', async () => {
    preparar();
    const guardados: Blob[] = [];
    Object.assign(URL, { createObjectURL: (blob: Blob) => (guardados.push(blob), 'blob:falso'), revokeObjectURL: vi.fn() });
    const nombres: string[] = [];
    const clic = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
      nombres.push(this.download);
    });
    montar('/reportes');
    const boton = await screen.findByRole('button', { name: 'Descargar CSV' });
    await waitFor(() => expect(boton).toBeEnabled());
    await userEvent.setup().click(boton);

    await waitFor(() => expect(guardados).toHaveLength(1));
    expect(nombres).toEqual(['reporte-diario-2026-11-22.csv']);
    const bytes = new Uint8Array(await guardados[0]!.arrayBuffer());
    expect([...bytes.slice(0, 3)]).toEqual([0xef, 0xbb, 0xbf]);
    expect(new TextDecoder('utf-8', { ignoreBOM: true }).decode(bytes)).toContain('Luis Pérez,42,1024.8,210.5,,,T1 T2');
    clic.mockRestore();
    Reflect.deleteProperty(URL, 'createObjectURL');
    Reflect.deleteProperty(URL, 'revokeObjectURL');
  });

  it('el menu tiene «Reportes» en «Análisis»', async () => {
    preparar();
    montar('/reportes');
    const grupo = await screen.findByRole('list', { name: 'Análisis' });
    expect(within(grupo).getByRole('link', { name: 'Reportes' })).toHaveAttribute('href', '/reportes');
  });
});

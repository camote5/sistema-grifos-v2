import type { PendienteDelAsistente } from '@grifo/compartido/api';
import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, FuenteFalsa, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

const RUTA = `${BASE}/api/v1/asistente/pendientes`;

function pendiente(tipo: string, prioridad: number, titulo: string, destino: string | null, mas: Partial<PendienteDelAsistente> = {}): PendienteDelAsistente {
  return { clave: `${tipo}:sede`, prioridad, tipo, titulo, detalle: `Detalle de ${titulo}.`, destino, desde: null, cuenta: 1, ...mas };
}

const SUNAT = pendiente('sunat_sin_entregar', 1, 'SUNAT · 2 sin entregar', 'comprobantes', { detalle: 'Hay 2 comprobantes sin entregar a SUNAT desde el 02/12/2026 08:10.', cuenta: 2 });
const EQUIPO = pendiente('activacion_pendiente', 4, 'Equipo por activar: «Tablet de la isla 2»', 'solicitudes');
const CAJA = pendiente('caja_abierta_de_dias_anteriores', 5, 'Caja abierta hace 2 días: Jorge Paucar', 'cajas');
const TRES = [SUNAT, EQUIPO, CAJA];

/** Sesión del rol dado y lo que el asistente responde en `/pendientes` (una lista o una respuesta entera); cuenta las veces que se pide. */
function preparar(responder: () => ReadonlyArray<PendienteDelAsistente> | Response, rol = 'ADMIN') {
  const visto = { pedidos: 0 };
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.get(`${BASE}/api/v1/asistente/historial`, () => HttpResponse.json({ turnos: [], hayMas: false })),
    http.get(RUTA, () => {
      visto.pedidos += 1;
      const respuesta = responder();
      return respuesta instanceof Response ? respuesta : HttpResponse.json({ pendientes: respuesta, total: respuesta.length });
    }),
  );
  return visto;
}

const region = () => screen.getByRole('region', { name: 'Pendientes' });
const sinRegion = () => expect(screen.queryByRole('region', { name: 'Pendientes' })).not.toBeInTheDocument();
const chat = () => screen.findByLabelText('Tu pregunta');

describe('Pendientes de PetroIA', () => {
  beforeEach(() => fingirPantalla(true));
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('pinta la lista en el orden que llega, cada fila con su enlace a la sección, sobre la conversación', async () => {
    preparar(() => TRES);
    montar('/asistente');
    await waitFor(() => expect(region()).toBeInTheDocument());
    expect(within(region()).getByRole('heading', { name: 'Pendientes (3)' })).toBeInTheDocument();
    const lista = within(region()).getByRole('list');
    expect(lista.tagName).toBe('OL');
    const filas = within(lista).getAllByRole('listitem');
    expect(filas.map((f) => f.querySelector('.asistente-pendientes__nombre')?.textContent)).toEqual([SUNAT.titulo, EQUIPO.titulo, CAJA.titulo]);
    const enlaces = within(lista).getAllByRole('link');
    expect(enlaces.map((e) => e.getAttribute('href'))).toEqual(['/comprobantes', '/solicitudes', '/cajas']);
    expect(enlaces[0]).toHaveAccessibleName(/^SUNAT · 2 sin entregar/);
    // El detalle va como texto secundario y en el `title`; la flecha es un adorno.
    expect(enlaces[0]).toHaveTextContent('Hay 2 comprobantes sin entregar a SUNAT desde el 02/12/2026 08:10.');
    expect(enlaces[0]).toHaveAttribute('title', SUNAT.detalle);
    expect(enlaces[0]!.querySelector('.asistente-pendientes__flecha')).toHaveAttribute('aria-hidden', 'true');
    // SUNAT lleva el tono de alerta; los demás no.
    expect(filas.map((f) => f.classList.contains('asistente-pendientes__fila--alerta'))).toEqual([true, false, false]);
    // No hay cómo descartar un pendiente.
    expect(within(region()).queryByRole('button')).not.toBeInTheDocument();
    // Fija: está antes de la conversación y fuera del contenedor que se desplaza.
    const conversacion = screen.getByRole('log', { name: 'Conversación con el asistente' });
    expect(conversacion).not.toContainElement(region());
    expect(region().compareDocumentPosition(conversacion) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('el enlace lleva a la sección', async () => {
    preparar(() => [CAJA]);
    servidor.use(http.get(`${BASE}/api/v1/cajas`, () => HttpResponse.json([])));
    const enrutador = montar('/asistente');
    await userEvent.click(await screen.findByRole('link', { name: /^Caja abierta hace 2 días: Jorge Paucar/ }));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/cajas'));
  });

  it('sin pendientes no dibuja nada, ni el encabezado', async () => {
    const visto = preparar(() => []);
    montar('/asistente');
    await chat();
    await waitFor(() => expect(visto.pedidos).toBe(1));
    sinRegion();
    expect(screen.queryByText(/Pendientes \(/)).not.toBeInTheDocument();
  });

  it('con más de cinco muestra cinco y «y 2 más», con el total en el encabezado', async () => {
    const siete = Array.from({ length: 7 }, (_, i) => pendiente(`tipo_${i}`, 5, `Pendiente ${i + 1}`, 'cajas'));
    preparar(() => siete);
    montar('/asistente');
    await waitFor(() => expect(region()).toBeInTheDocument());
    expect(within(region()).getByRole('heading', { name: 'Pendientes (7)' })).toBeInTheDocument();
    expect(within(region()).getAllByRole('listitem')).toHaveLength(5);
    expect(within(region()).getByText('y 2 más')).toBeInTheDocument();
    expect(within(region()).queryByText('Pendiente 6')).not.toBeInTheDocument();
  });

  it('en el centro cada fila dice de qué sede es, y un destino desconocido se lee sin enlace', async () => {
    preparar(
      () => [pendiente('estacion_bloqueada', 2, 'Estación bloqueada', 'estaciones', { clave: 'estacion_bloqueada:N01:1', sede: 'N01', sedeNombre: 'Sede Norte' }), pendiente('otro', 5, 'Algo nuevo', 'seccion-que-no-existe')],
      'DUENO',
    );
    montar('/asistente');
    await waitFor(() => expect(region()).toBeInTheDocument());
    expect(within(region()).getByRole('link', { name: /^Estación bloqueada Sede Norte/ })).toHaveAttribute('href', '/estaciones');
    expect(within(region()).getAllByRole('link')).toHaveLength(1);
    expect(within(region()).getByText('Algo nuevo')).toBeInTheDocument();
  });

  it('si la consulta falla no se muestra nada y el chat sigue funcionando', async () => {
    const visto = preparar(() => new HttpResponse(null, { status: 503 }));
    servidor.use(
      http.post(`${BASE}/api/v1/asistente/preguntar`, () =>
        HttpResponse.json({ respuesta: 'Ayer se vendieron S/ 1,024.80.', origen: 'plantilla', herramienta: 'ventas', verificada: true, generadoEn: '2026-12-03T09:00:00-05:00' }),
      ),
    );
    montar('/asistente');
    await userEvent.type(await chat(), '¿Cuánto se vendió ayer?');
    await userEvent.click(screen.getByRole('button', { name: 'Enviar' }));
    expect(await screen.findByText('Ayer se vendieron S/ 1,024.80.')).toBeInTheDocument();
    expect(visto.pedidos).toBe(1); // sin reintentos
    sinRegion();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('con un aviso en vivo vuelve a pedirla: lo resuelto desaparece, y si entonces falla no queda la lista vieja', async () => {
    vi.stubGlobal('EventSource', FuenteFalsa);
    FuenteFalsa.todas = [];
    let estado: ReadonlyArray<PendienteDelAsistente> | Response = TRES;
    const visto = preparar(() => estado);
    servidor.use(http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => HttpResponse.json({ ticket: 't' })));
    montar('/asistente');
    await waitFor(() => expect(region()).toBeInTheDocument());
    await waitFor(() => expect(FuenteFalsa.todas).toHaveLength(1));
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'], shouldAdvanceTime: true });
    // Al conectarse se pone al día una vez.
    act(() => FuenteFalsa.todas[0]!.emitir('open'));
    await waitFor(() => expect(visto.pedidos).toBe(2));
    // El administrador cierra la caja vieja: llega «caja» (junto con otros dos avisos) y la lista se pide una sola vez más.
    estado = [SUNAT, EQUIPO];
    act(() => {
      FuenteFalsa.todas[0]!.emitir('caja');
      FuenteFalsa.todas[0]!.emitir('comprobante');
      FuenteFalsa.todas[0]!.emitir('novedad');
    });
    await act(() => vi.advanceTimersByTimeAsync(5_000));
    await waitFor(() => expect(within(region()).getByRole('heading', { name: 'Pendientes (2)' })).toBeInTheDocument());
    expect(within(region()).queryByText(CAJA.titulo)).not.toBeInTheDocument();
    expect(visto.pedidos).toBe(3);
    // El asistente deja de responder: no se sigue mostrando una lista que ya no se puede confirmar.
    estado = new HttpResponse(null, { status: 503 });
    act(() => FuenteFalsa.todas[0]!.emitir('activacion-resuelta'));
    await act(() => vi.advanceTimersByTimeAsync(5_000));
    await waitFor(() => sinRegion());
    expect(screen.getByLabelText('Tu pregunta')).toBeInTheDocument();
    // Y vuelve cuando responde otra vez (aquí, por el aviso; sin avisos, a los 60 s).
    estado = [SUNAT];
    act(() => FuenteFalsa.todas[0]!.emitir('bloqueo'));
    await act(() => vi.advanceTimersByTimeAsync(5_000));
    await waitFor(() => expect(within(region()).getByRole('heading', { name: 'Pendientes (1)' })).toBeInTheDocument());
  });

  it('se vuelve a pedir cada 60 s', async () => {
    // El reloj se finge antes de montar: el sondeo arma su espera al montarse.
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'], shouldAdvanceTime: true });
    const visto = preparar(() => TRES);
    montar('/asistente');
    await waitFor(() => expect(region()).toBeInTheDocument());
    expect(visto.pedidos).toBe(1);
    await act(() => vi.advanceTimersByTimeAsync(59_000));
    expect(visto.pedidos).toBe(1);
    await act(() => vi.advanceTimersByTimeAsync(2_000));
    await waitFor(() => expect(visto.pedidos).toBe(2));
  });

  it('también sale en el chat de la burbuja, y se pide otra vez cada vez que se abre', async () => {
    const visto = preparar(() => TRES);
    montar('/');
    await userEvent.click(await screen.findByRole('button', { name: /^Abrir PetroIA/ }));
    const panel = await screen.findByRole('dialog', { name: 'PetroIA' });
    await waitFor(() => expect(within(panel).getByRole('region', { name: 'Pendientes' })).toBeInTheDocument());
    expect(within(panel).getAllByRole('link', { name: /sin entregar|por activar|Caja abierta/ })).toHaveLength(3);
    expect(visto.pedidos).toBe(1);
    await userEvent.click(within(panel).getByRole('button', { name: 'Cerrar PetroIA' }));
    await userEvent.click(await screen.findByRole('button', { name: /^Abrir PetroIA/ }));
    await waitFor(() => expect(visto.pedidos).toBe(2));
  });

  it('los estilos van en clases: la lista fuera de lo que se desplaza y un renglón más en el panel de la burbuja', () => {
    const css = readFileSync(join(__dirname, 'asistente.css'), 'utf8');
    expect(css).toMatch(/\.asistente-pendientes\s*\{/);
    expect(css).toMatch(/\.asistente-pendientes__fila--alerta \.asistente-pendientes__enlace\s*\{[^}]*var\(--g-rojo-fondo\)/);
    const burbuja = readFileSync(join(__dirname, '../../componentes/petroia/petroia.css'), 'utf8');
    expect(burbuja).toMatch(/\.petroia-panel:has\(> \.asistente-pendientes\)\s*\{[^}]*grid-template-rows:\s*auto auto minmax\(0, 1fr\) auto auto auto/);
  });
});

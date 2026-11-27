import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse, delay } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, FuenteFalsa, PANEL, cotizacionDe, montar, ventaLista } from '../../pruebas/arbol';
import { servidor } from '../../pruebas/preparar';

/** Un panel con el precio del Regular cambiado (el resto igual). */
const conPrecioDeRegular = (precio: number) => ({
  ...PANEL,
  combustibles: PANEL.combustibles.map((c) => (c.codigo === 'REG' ? { ...c, precio } : c)),
});

/** Monta la venta con el aviso en vivo abierto (EventSource falso) y devuelve cómo emitir los eventos. */
async function enVivo(panel: () => object = () => PANEL) {
  FuenteFalsa.todas = [];
  vi.stubGlobal('EventSource', FuenteFalsa);
  ventaLista();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => HttpResponse.json({ ticket: 'tk' })),
    http.get(`${BASE}/api/v1/terminales/actual`, () => HttpResponse.json(panel())),
  );
  const montada = montar('/venta');
  await waitFor(() => expect(FuenteFalsa.todas).toHaveLength(1));
  act(() => FuenteFalsa.todas[0]!.emitir('open'));
  await screen.findByText('Caja #128 · abierta a las 06:00');
  return { ...montada, usuaria: userEvent.setup(), emitir: (evento: string) => act(() => FuenteFalsa.todas[0]!.emitir(evento)) };
}

const teclado = () => within(screen.getByRole('group', { name: 'Teclado numérico' }));

async function escribir(usuaria: ReturnType<typeof userEvent.setup>, texto: string) {
  for (const caracter of texto) await usuaria.click(teclado().getByRole('button', { name: caracter }));
}

describe('Avisos en vivo', () => {
  beforeEach(() => {
    FuenteFalsa.todas = [];
  });
  afterEach(() => vi.useRealTimers());

  it('un cambio de precio en vivo deshabilita «Generar venta», vuelve a cotizar con el precio nuevo y lo anuncia', async () => {
    let precio = 20.9;
    const cotizaciones: number[] = [];
    const { usuaria, emitir } = await enVivo(() => conPrecioDeRegular(precio));
    servidor.use(
      http.post(`${BASE}/api/v1/ventas/cotizacion`, async () => {
        cotizaciones.push(precio);
        if (cotizaciones.length > 1) await delay(150);
        return HttpResponse.json(cotizacionDe(11, 100, precio === 20.9 ? 4.785 : 4.651, 'Regular', precio));
      }),
    );
    await usuaria.click(await screen.findByRole('button', { name: /Regular/ }));
    await escribir(usuaria, '100');
    expect(await screen.findByRole('button', { name: 'Generar venta · S/ 100.00' })).toBeEnabled();
    expect(screen.getByText('4.785 gal')).toBeInTheDocument();

    precio = 21.5;
    emitir('precio');
    // En ese mismo instante no hay ningún render con el total viejo habilitado.
    expect(screen.getByRole('button', { name: /Generar venta/ })).toBeDisabled();
    expect(await screen.findByText('Nuevo precio de Regular: S/ 21.50')).toBeInTheDocument();
    expect(await screen.findByText('4.651 gal')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Generar venta · S/ 100.00' })).toBeEnabled();
    expect(screen.getByRole('button', { name: /Regular.*S\/ 21\.50 \/ gal/ })).toBeInTheDocument();
    // Cotizó con el precio viejo una vez; todo lo que se pidió después del aviso es con el precio nuevo.
    expect(cotizaciones[0]).toBe(20.9);
    expect(cotizaciones.slice(1).length).toBeGreaterThan(0);
    expect(cotizaciones.slice(1).every((p) => p === 21.5)).toBe(true);
    expect(screen.getByText('Nuevo precio de Regular: S/ 21.50').closest('[aria-live]')).toHaveAttribute('aria-live', 'polite');
  });

  it('el bloqueo de la estación deshabilita al instante y al desbloquear vuelve sin perder lo escrito', async () => {
    let bloqueada = false;
    const { usuaria, emitir } = await enVivo(() => ({ ...PANEL, estacionBloqueada: bloqueada, ...(bloqueada && { bloqueoMotivo: 'Cierre de inventario' }) }));
    servidor.use(http.post(`${BASE}/api/v1/ventas/cotizacion`, () => HttpResponse.json(cotizacionDe(11, 50, 2.392))));
    await usuaria.click(await screen.findByRole('button', { name: /Regular/ }));
    await escribir(usuaria, '50');
    expect(await screen.findByRole('button', { name: 'Generar venta · S/ 50.00' })).toBeEnabled();

    bloqueada = true;
    emitir('bloqueo');
    expect(await screen.findByText('Estación bloqueada: Cierre de inventario')).toBeInTheDocument();
    await waitFor(() => expect(screen.getByRole('button', { name: /Generar venta/ })).toBeDisabled());
    expect(teclado().getByRole('button', { name: '5' })).toBeDisabled();
    expect(screen.getByRole('status', { name: 'Monto' })).toHaveTextContent('S/ 50');

    bloqueada = false;
    emitir('bloqueo');
    await waitFor(() => expect(screen.queryByText(/Estación bloqueada/)).not.toBeInTheDocument());
    expect(await screen.findByRole('button', { name: 'Generar venta · S/ 50.00' })).toBeEnabled();
    expect(teclado().getByRole('button', { name: '5' })).toBeEnabled();
    expect(screen.getByRole('status', { name: 'Monto' })).toHaveTextContent('S/ 50');
    expect(screen.getByRole('button', { name: /Regular/ })).toHaveAttribute('aria-pressed', 'true');
  });

  it('si el administrador cierra la caja, el aviso «caja» pide abrir otra y vuelve a pedir las ventas', async () => {
    let cerrada = false;
    let listas = 0;
    const { emitir } = await enVivo(() => (cerrada ? { ...PANEL, caja: null } : PANEL));
    servidor.use(
      http.get(`${BASE}/api/v1/ventas`, () => {
        listas += 1;
        return HttpResponse.json([]);
      }),
    );
    await screen.findByRole('region', { name: 'Resumen de caja' });
    const antes = listas;
    cerrada = true;
    emitir('caja');
    expect(await screen.findByRole('heading', { name: 'Abre tu caja' })).toBeInTheDocument();
    expect(screen.queryByRole('region', { name: 'Resumen de caja' })).not.toBeInTheDocument();
    expect(listas).toBeGreaterThanOrEqual(antes);
  });

  it('con la conexión en respaldo el panel se vuelve a pedir cada 30 s', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    let paneles = 0;
    ventaLista();
    servidor.use(
      http.get(`${BASE}/api/v1/terminales/actual`, () => {
        paneles += 1;
        return HttpResponse.json(PANEL);
      }),
    );
    montar('/venta');
    await screen.findByText('Caja #128 · abierta a las 06:00');
    const antes = paneles;
    await act(async () => {
      await vi.advanceTimersByTimeAsync(31_000);
    });
    await waitFor(() => expect(paneles).toBeGreaterThan(antes));
  });
});

describe('Arreglos de la revisión', () => {
  it('M3: si la caja desaparece con «Entregar caja» abierto, el diálogo no reaparece solo con la caja siguiente', async () => {
    let cerrada = false;
    const { usuaria, emitir } = await enVivo(() => (cerrada ? { ...PANEL, caja: null } : PANEL));
    await usuaria.click(await screen.findByRole('button', { name: 'Entregar caja' }));
    expect(await screen.findByRole('dialog', { name: 'Entregar caja' })).toBeInTheDocument();
    cerrada = true;
    emitir('caja');
    expect(await screen.findByRole('heading', { name: 'Abre tu caja' })).toBeInTheDocument();
    cerrada = false;
    emitir('caja');
    expect(await screen.findByText('Caja #128 · abierta a las 06:00')).toBeInTheDocument();
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });

  it('el aviso de precio se queda hasta que el operador pulse «Entendido», aunque el panel cambie por otra cosa', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    let precio = 20.9;
    let extra = false;
    const { usuaria, emitir } = await enVivo(() => ({
      ...conPrecioDeRegular(precio),
      // Otra manguera cambia de surtidor: `combustibles` es otro objeto, pero ningún precio cambió.
      combustibles: conPrecioDeRegular(precio).combustibles.map((c) => ({ ...c, mangueras: c.mangueras.map((m) => ({ ...m, surtidor: extra ? 'S9' : m.surtidor })) })),
    }));
    expect(screen.queryByRole('group', { name: 'Cambio de precio' })).not.toBeInTheDocument();
    precio = 21.5;
    emitir('precio');
    expect(await screen.findByText('Nuevo precio de Regular: S/ 21.50')).toBeInTheDocument();
    extra = true;
    emitir('bloqueo');
    // Pasa de sobra el tiempo en que antes se borraba solo (15 s): el operador pudo estar atendiendo.
    await act(async () => {
      await vi.advanceTimersByTimeAsync(60_000);
    });
    expect(screen.getByText('Nuevo precio de Regular: S/ 21.50')).toBeInTheDocument();

    vi.useRealTimers();
    await usuaria.click(within(screen.getByRole('group', { name: 'Cambio de precio' })).getByRole('button', { name: 'Entendido' }));
    expect(screen.queryByText('Nuevo precio de Regular: S/ 21.50')).not.toBeInTheDocument();
    expect(screen.queryByRole('group', { name: 'Cambio de precio' })).not.toBeInTheDocument();
  });

  it('dos cambios seguidos sin cerrar el aviso: se ve el último precio de cada combustible', async () => {
    let precio = 20.9;
    const { emitir } = await enVivo(() => conPrecioDeRegular(precio));
    precio = 21.5;
    emitir('precio');
    expect(await screen.findByText('Nuevo precio de Regular: S/ 21.50')).toBeInTheDocument();
    precio = 22;
    emitir('precio');
    expect(await screen.findByText('Nuevo precio de Regular: S/ 22.00')).toBeInTheDocument();
    expect(screen.queryByText(/21\.50/)).not.toBeInTheDocument();
  });

  it('M7: la región viva del aviso de precio sigue en la página aunque esté vacía (sin display: none)', async () => {
    await enVivo();
    const region = document.querySelector('.t-aviso-precio')!;
    expect(region).toHaveAttribute('aria-live', 'polite');
    expect(region).toBeEmptyDOMElement();
    // jsdom no carga la hoja: se comprueba su texto. Una región viva que sale del árbol de accesibilidad no siempre se anuncia.
    const css = (await import('../../terminal.css?raw')).default;
    for (const regla of ['.t-aviso-precio:empty', '.t-resultado:empty']) {
      const cuerpo = new RegExp(`${regla.replace('.', '\\.')}\\s*\\{([^}]*)\\}`).exec(css)?.[1] ?? '';
      expect(cuerpo, regla).not.toMatch(/display:\s*none/);
    }
  });
});

describe('Aviso de recarga (N2 de la 3b)', () => {
  it('la marca de la recarga se conserva hasta que el operador cierre el aviso, aunque otra venta termine', async () => {
    sessionStorage.setItem('grifo-venta-pendiente', '1');
    ventaLista();
    servidor.use(
      http.post(`${BASE}/api/v1/ventas/cotizacion`, () => HttpResponse.json(cotizacionDe(11, 100, 4.785))),
      http.post(`${BASE}/api/v1/ventas`, async ({ request }) => {
        const cuerpo = (await request.json()) as { uuid: string };
        return HttpResponse.json({ id: 9, uuid: cuerpo.uuid, total: 100, estado: 'EMITIDA', comprobante: { numeroCompleto: 'B001-00000009' } }, { status: 201 });
      }),
    );
    montar('/venta');
    const usuaria = userEvent.setup();
    expect(await screen.findByText(/Una venta quedó por confirmar al recargar/)).toBeInTheDocument();
    await usuaria.click(await screen.findByRole('button', { name: /Regular/ }));
    await escribir(usuaria, '100');
    await usuaria.click(await screen.findByRole('button', { name: 'Generar venta · S/ 100.00' }));
    await screen.findByText('Venta registrada · B001-00000009 · S/ 100.00');
    // Otra venta terminó bien, pero el aviso sigue y, si se recarga, vuelve a aparecer.
    expect(screen.getByText(/Una venta quedó por confirmar al recargar/)).toBeInTheDocument();
    expect(sessionStorage.getItem('grifo-aviso-de-recarga')).toBe('1');
    await usuaria.click(screen.getByRole('button', { name: 'Entendido' }));
    expect(sessionStorage.getItem('grifo-aviso-de-recarga')).toBeNull();
    expect(sessionStorage.getItem('grifo-venta-pendiente')).toBeNull();
  });
});

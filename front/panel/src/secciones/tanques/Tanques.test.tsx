import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

function tanque(sobrescribir: Record<string, unknown> = {}) {
  return {
    id: 1,
    estacionId: 1,
    codigo: 'TQ-01',
    productoId: 5,
    productoCodigo: 'G90',
    productoNombre: 'Gasohol 90',
    capacidadGal: 10000,
    nivelMinimoGal: 2000,
    nivelCriticoGal: 500.5,
    activo: true,
    unidad: 'GAL',
    // Registrado hace dos días: no es una corrección reciente.
    creadoEn: '2026-11-21T10:00:00Z',
    ramales: [
      { id: 71, codigo: 'G-R-1', numero: 1, activo: true, mangueraCodigo: 'M-1-1' },
      { id: 72, codigo: 'G-R-2', numero: 2, activo: true },
      { id: 73, codigo: 'G-R-3', numero: 3, activo: false },
    ],
    ...sobrescribir,
  };
}

const COMBUSTIBLES = [
  { id: 5, codigo: 'G90', nombre: 'Gasohol 90', tipo: 'COMBUSTIBLE', unidad: 'GAL', activo: true },
  { id: 6, codigo: 'GNV', nombre: 'Gas natural', tipo: 'COMBUSTIBLE', unidad: 'M3', activo: true },
];

type Envio = { metodo: string; ruta: string; cuerpo: unknown };

function preparar(rol = 'ADMIN', tanques: Array<ReturnType<typeof tanque>> = [tanque()]) {
  const envios: Envio[] = [];
  const pedidos = { lista: 0, productos: [] as URLSearchParams[] };
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.get(`${BASE}/api/v1/tanques`, () => {
      pedidos.lista += 1;
      return HttpResponse.json(tanques);
    }),
    http.get(`${BASE}/api/v1/tanques/1`, () => HttpResponse.json(tanques[0])),
    http.get(`${BASE}/api/v1/productos`, ({ request }) => {
      pedidos.productos.push(new URL(request.url).searchParams);
      return HttpResponse.json(COMBUSTIBLES);
    }),
  );
  return { envios, pedidos };
}

function aceptar(envios: Envio[], metodo: 'put' | 'post' | 'delete', ruta: string, respuesta: () => Response) {
  servidor.use(
    http[metodo](`${BASE}/api/v1${ruta}`, async ({ request }) => {
      envios.push({ metodo: metodo.toUpperCase(), ruta, cuerpo: metodo === 'delete' ? null : await request.json().catch(() => null) });
      return respuesta();
    }),
  );
}

describe('Tanques', () => {
  beforeEach(() => fingirPantalla(true));
  afterEach(() => vi.unstubAllGlobals());

  it('lista los tanques con la unidad de su combustible y ofrece «Tanques» en el menu', async () => {
    preparar('ADMIN', [tanque(), tanque({ id: 2, codigo: 'TQ-02', productoNombre: 'Gas natural', unidad: 'M3', capacidadGal: 5000 })]);
    montar('/tanques');
    const fila = (await screen.findByRole('rowheader', { name: 'TQ-01' })).closest('tr')!;
    expect(within(fila).getByText('Gasohol 90')).toBeInTheDocument();
    expect(within(fila).getByText('10,000.000 gal')).toBeInTheDocument();
    expect(within(fila).getByText('500.500 gal')).toBeInTheDocument();
    expect(within(fila).getByText('Activo')).toBeInTheDocument();
    expect(within(fila).getByRole('link', { name: 'Editar TQ-01' })).toHaveAttribute('href', '/tanques/1');
    expect(within(screen.getByRole('rowheader', { name: 'TQ-02' }).closest('tr')!).getByText('5,000.00 m³')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Tanques' })).toHaveAttribute('aria-current', 'page');
    expect(screen.getByRole('link', { name: 'Nuevo tanque' })).toHaveAttribute('href', '/tanques/nuevo');
  });

  it('el DUENO ve la lista sin «Nuevo tanque» ni «Editar» y no puede abrir el formulario', async () => {
    preparar('DUENO');
    const enrutador = montar('/tanques');
    await screen.findByRole('rowheader', { name: 'TQ-01' });
    expect(screen.queryByRole('link', { name: 'Nuevo tanque' })).not.toBeInTheDocument();
    expect(screen.queryByRole('link', { name: /^Editar/ })).not.toBeInTheDocument();
    await enrutador.navigate('/tanques/nuevo');
    expect(await screen.findByText('Solo el administrador puede registrar o editar tanques.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Registrar tanque' })).not.toBeInTheDocument();
  });

  it('crear valida la regla antes de enviar y manda los valores como texto', async () => {
    const { envios, pedidos } = preparar();
    aceptar(envios, 'post', '/tanques', () => HttpResponse.json(tanque({ id: 9, codigo: 'TQ-09' }), { status: 201 }));
    const enrutador = montar('/tanques/nuevo');
    const usuario = userEvent.setup();
    await usuario.type(await screen.findByLabelText('Código'), 'TQ-09');
    await usuario.selectOptions(screen.getByLabelText('Combustible'), '5');
    expect(pedidos.productos[0]!.get('tipo')).toBe('COMBUSTIBLE');
    expect(pedidos.productos[0]!.get('soloActivos')).toBe('true');
    expect(screen.getByLabelText('Capacidad (gal)')).toBeInTheDocument();
    await usuario.type(screen.getByLabelText('Capacidad (gal)'), '10000');
    await usuario.type(screen.getByLabelText('Nivel mínimo (gal)'), '2000,5');
    await usuario.type(screen.getByLabelText('Nivel crítico (gal)'), '2500');
    await usuario.click(screen.getByRole('button', { name: 'Registrar tanque' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('El nivel crítico debe ser menor que el mínimo, y el mínimo menor que la capacidad.');
    expect(envios).toHaveLength(0);

    const critico = screen.getByLabelText('Nivel crítico (gal)');
    await usuario.clear(critico);
    await usuario.type(critico, '500');
    await usuario.click(screen.getByRole('button', { name: 'Registrar tanque' }));
    await waitFor(() => expect(envios).toHaveLength(1));
    expect(envios[0]).toEqual({
      metodo: 'POST',
      ruta: '/tanques',
      cuerpo: {
        estacionId: 1,
        codigo: 'TQ-09',
        productoId: 5,
        capacidadGal: '10000',
        nivelMinimoGal: '2000.5',
        nivelCriticoGal: '500',
        ramales: 1,
      },
    });
    expect(await screen.findByText('Tanque TQ-09 registrado.')).toBeInTheDocument();
    expect(enrutador.state.location.pathname).toBe('/tanques');
  });

  it('un valor mal escrito marca el campo y no envia', async () => {
    const { envios } = preparar();
    montar('/tanques/nuevo');
    const usuario = userEvent.setup();
    await usuario.type(await screen.findByLabelText('Código'), 'TQ-09');
    await usuario.selectOptions(screen.getByLabelText('Combustible'), '5');
    await usuario.type(screen.getByLabelText('Capacidad (gal)'), '1e4');
    await usuario.type(screen.getByLabelText('Nivel mínimo (gal)'), '2000');
    await usuario.click(screen.getByRole('button', { name: 'Registrar tanque' }));
    expect(await screen.findByText(/Escribe la capacidad con números/)).toBeInTheDocument();
    expect(screen.getByLabelText('Capacidad (gal)')).toHaveAttribute('aria-invalid', 'true');
    expect(screen.getByText(/Escribe el nivel crítico con números/)).toBeInTheDocument();
    expect(envios).toHaveLength(0);
  });

  it('si la API rechaza igual el tanque, se muestra su detalle', async () => {
    const { envios } = preparar();
    aceptar(envios, 'post', '/tanques', () =>
      HttpResponse.json({ title: 'Conflicto', detail: 'Ya existe un tanque con el código TQ-09' }, { status: 409 }),
    );
    montar('/tanques/nuevo');
    const usuario = userEvent.setup();
    await usuario.type(await screen.findByLabelText('Código'), 'TQ-09');
    await usuario.selectOptions(screen.getByLabelText('Combustible'), '6');
    expect(screen.getByLabelText('Capacidad (m³)')).toBeInTheDocument();
    await usuario.type(screen.getByLabelText('Capacidad (m³)'), '5000');
    await usuario.type(screen.getByLabelText('Nivel mínimo (m³)'), '1000');
    await usuario.type(screen.getByLabelText('Nivel crítico (m³)'), '200');
    await usuario.click(screen.getByRole('button', { name: 'Registrar tanque' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Ya existe un tanque con el código TQ-09');
  });

  it('editar un tanque antiguo solo permite niveles, estado y ramales; envia lo que cambio', async () => {
    const { envios } = preparar();
    aceptar(envios, 'put', '/tanques/1', () => HttpResponse.json(tanque()));
    const enrutador = montar('/tanques/1');
    const usuario = userEvent.setup();
    expect(await screen.findByRole('heading', { level: 1, name: 'Tanque TQ-01' })).toBeInTheDocument();
    expect(screen.getByText('La capacidad y el combustible no se editan.')).toBeInTheDocument();
    expect(screen.queryByLabelText('Capacidad (gal)')).not.toBeInTheDocument();
    expect(screen.getByLabelText('Ramales activos')).toHaveValue('2');
    const minimo = screen.getByLabelText('Nivel mínimo (gal)');
    expect(minimo).toHaveValue('2000');
    await usuario.clear(minimo);
    await usuario.type(minimo, '1800');
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    await waitFor(() => expect(envios).toHaveLength(1));
    expect(envios[0]).toEqual({
      metodo: 'PUT',
      ruta: '/tanques/1',
      cuerpo: { nivelMinimoGal: '1800', nivelCriticoGal: '500.5', activo: true },
    });
    expect(await screen.findByText('Tanque TQ-01 actualizado.')).toBeInTheDocument();
    expect(enrutador.state.location.pathname).toBe('/tanques');
  });

  it('bajar los ramales desde el formulario se rechaza antes de enviar; subirlos viaja', async () => {
    const { envios } = preparar();
    aceptar(envios, 'put', '/tanques/1', () => HttpResponse.json(tanque()));
    montar('/tanques/1');
    const usuario = userEvent.setup();
    const ramales = await screen.findByLabelText('Ramales activos');
    await usuario.clear(ramales);
    await usuario.type(ramales, '1');
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    expect(await screen.findByText(/Para quitar un ramal, retíralo/)).toBeInTheDocument();
    expect(envios).toHaveLength(0);
    await usuario.clear(ramales);
    await usuario.type(ramales, '3');
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    await waitFor(() => expect(envios).toHaveLength(1));
    expect(envios[0]!.cuerpo).toMatchObject({ ramales: 3 });
  });

  it('tras retirar un ramal, guardar solo un nivel no envia ramales (la API crearia uno nuevo)', async () => {
    const { envios } = preparar();
    let actual = tanque();
    servidor.use(http.get(`${BASE}/api/v1/tanques/1`, () => HttpResponse.json(actual)));
    aceptar(envios, 'delete', '/tanques/1/ramales/72', () => {
      actual = tanque({
        ramales: [
          { id: 71, codigo: 'G-R-1', numero: 1, activo: true, mangueraCodigo: 'M-1-1' },
          { id: 72, codigo: 'G-R-2', numero: 2, activo: false },
          { id: 73, codigo: 'G-R-3', numero: 3, activo: false },
        ],
      });
      return new HttpResponse(null, { status: 204 });
    });
    aceptar(envios, 'put', '/tanques/1', () => HttpResponse.json(tanque()));
    montar('/tanques/1');
    const usuario = userEvent.setup();
    expect(await screen.findByLabelText('Ramales activos')).toHaveValue('2');
    await usuario.click(await screen.findByRole('button', { name: 'Retirar G-R-2' }));
    await waitFor(() => expect(screen.getByLabelText('Ramales activos')).toHaveValue('1'));
    const minimo = screen.getByLabelText('Nivel mínimo (gal)');
    await usuario.clear(minimo);
    await usuario.type(minimo, '1800');
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    await waitFor(() => expect(envios).toHaveLength(2));
    expect(envios[1]).toEqual({
      metodo: 'PUT',
      ruta: '/tanques/1',
      cuerpo: { nivelMinimoGal: '1800', nivelCriticoGal: '500.5', activo: true },
    });
  });

  it('los campos sin editar siguen los datos nuevos (otro administrador); lo editado no se pisa', async () => {
    const { envios } = preparar();
    let actual = tanque();
    servidor.use(http.get(`${BASE}/api/v1/tanques/1`, () => HttpResponse.json(actual)));
    aceptar(envios, 'delete', '/tanques/1/ramales/72', () => {
      actual = tanque({ nivelMinimoGal: 1500, nivelCriticoGal: 300, activo: false });
      return new HttpResponse(null, { status: 204 });
    });
    montar('/tanques/1');
    const usuario = userEvent.setup();
    const critico = await screen.findByLabelText('Nivel crítico (gal)');
    await usuario.clear(critico);
    await usuario.type(critico, '450');
    await usuario.click(await screen.findByRole('button', { name: 'Retirar G-R-2' }));
    await waitFor(() => expect(screen.getByLabelText('Nivel mínimo (gal)')).toHaveValue('1500'));
    expect(screen.getByLabelText('Nivel crítico (gal)')).toHaveValue('450');
    expect(screen.getByLabelText('Activo')).not.toBeChecked();
  });

  it('un tanque con ramales no ofrece cambiar el combustible; sin ramales si', async () => {
    preparar('ADMIN', [tanque({ creadoEn: new Date().toISOString() })]);
    montar('/tanques/1');
    await screen.findByLabelText('Capacidad (gal)');
    expect(screen.queryByLabelText('Combustible')).not.toBeInTheDocument();
  });

  it('un tanque recien registrado y sin ramales si ofrece el combustible', async () => {
    preparar('ADMIN', [tanque({ creadoEn: new Date().toISOString(), ramales: [] })]);
    montar('/tanques/1');
    expect(await screen.findByLabelText('Combustible')).toHaveValue('5');
  });

  it('«Eliminar» del tanque espera mientras se guarda', async () => {
    const { envios } = preparar();
    servidor.use(
      http.put(`${BASE}/api/v1/tanques/1`, async () => {
        await new Promise((resolver) => setTimeout(resolver, 200));
        return HttpResponse.json(tanque());
      }),
    );
    montar('/tanques/1');
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Guardar' }));
    expect(screen.getByRole('button', { name: 'Eliminar TQ-01' })).toBeDisabled();
    expect(envios).toHaveLength(0);
    await screen.findByText('Tanque TQ-01 actualizado.');
  });

  it('el aviso de la lista se limpia del historial para que no reaparezca al recargar', async () => {
    preparar();
    const enrutador = montar('/tanques', undefined, { aviso: 'Tanque TQ-01 registrado.' });
    expect(await screen.findByText('Tanque TQ-01 registrado.')).toBeInTheDocument();
    await waitFor(() => expect(enrutador.state.location.state).toBeNull());
    expect(screen.getByText('Tanque TQ-01 registrado.')).toBeInTheDocument();
  });

  it('un tanque recien registrado deja corregir codigo, combustible y capacidad', async () => {
    const { envios } = preparar('ADMIN', [tanque({ creadoEn: new Date().toISOString() })]);
    aceptar(envios, 'put', '/tanques/1', () => HttpResponse.json(tanque()));
    montar('/tanques/1');
    const usuario = userEvent.setup();
    const capacidad = await screen.findByLabelText('Capacidad (gal)');
    expect(screen.getByLabelText('Código')).toHaveValue('TQ-01');
    await usuario.clear(capacidad);
    await usuario.type(capacidad, '12000');
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    await waitFor(() => expect(envios).toHaveLength(1));
    // El código y el combustible no cambiaron: no viajan.
    expect(envios[0]!.cuerpo).toEqual({ nivelMinimoGal: '2000', nivelCriticoGal: '500.5', activo: true, capacidadGal: '12000' });
  });

  it('retirar un ramal: solo los libres y activos tienen el boton; se envia el DELETE', async () => {
    const { envios } = preparar();
    aceptar(envios, 'delete', '/tanques/1/ramales/72', () => new HttpResponse(null, { status: 204 }));
    montar('/tanques/1');
    const usuario = userEvent.setup();
    const tabla = within(await screen.findByRole('table', { name: 'Ramales del tanque' }));
    // G-R-1 alimenta M-1-1 (ocupado) y G-R-3 ya está retirado: sin botón.
    expect(tabla.getByRole('rowheader', { name: 'G-R-1' }).closest('tr')).toHaveTextContent('M-1-1');
    expect(tabla.queryByRole('button', { name: 'Retirar G-R-1' })).not.toBeInTheDocument();
    expect(tabla.queryByRole('button', { name: 'Retirar G-R-3' })).not.toBeInTheDocument();
    expect(tabla.getByText('Retirado')).toBeInTheDocument();
    await usuario.click(tabla.getByRole('button', { name: 'Retirar G-R-2' }));
    expect(await screen.findByText('Ramal retirado.')).toBeInTheDocument();
    expect(envios[0]).toEqual({ metodo: 'DELETE', ruta: '/tanques/1/ramales/72', cuerpo: null });
  });

  it('eliminar fuera de plazo o con movimientos muestra el mensaje de la API y no sale del formulario', async () => {
    const { envios } = preparar();
    aceptar(envios, 'delete', '/tanques/1', () =>
      HttpResponse.json({ title: 'Conflicto', detail: 'El tanque TQ-01 tiene movimientos' }, { status: 409 }),
    );
    const enrutador = montar('/tanques/1');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Eliminar TQ-01' }));
    const dialogo = await screen.findByRole('dialog', { name: 'Eliminar TQ-01' });
    await usuario.click(within(dialogo).getByRole('button', { name: 'Sí, eliminar' }));
    expect(await within(dialogo).findByRole('alert')).toHaveTextContent('El tanque TQ-01 tiene movimientos');
    expect(enrutador.state.location.pathname).toBe('/tanques/1');
  });

  it('un tanque que no existe dice «No encontramos ese tanque»', async () => {
    preparar();
    servidor.use(
      http.get(`${BASE}/api/v1/tanques/99`, () => HttpResponse.json({ title: 'No encontrado', detail: 'No existe' }, { status: 404 })),
    );
    montar('/tanques/99');
    expect(await screen.findByText('No encontramos ese tanque')).toBeInTheDocument();
  });
});

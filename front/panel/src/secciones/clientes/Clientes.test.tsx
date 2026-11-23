import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

function cliente(i: number, sobrescribir: Record<string, unknown> = {}) {
  return {
    id: i,
    ruc: `2010000${String(i).padStart(4, '0')}`,
    razonSocial: `Transportes ${i} SAC`,
    direccion: `Av. Lima ${i}`,
    telefono: '987654321',
    email: `t${i}@correo.pe`,
    limiteCredito: 5000,
    saldoPendiente: 1250.5,
    disponible: 3749.5,
    activo: true,
    estadoLinea: 'ACTIVA',
    ...sobrescribir,
  };
}

type Envio = { metodo: string; ruta: string; cuerpo: unknown };

/** Un servidor de clientes que pagina como la API: `limite`, `antesDe` (cursor = desde dónde) y `q`. */
function preparar(rol: string, todos: Array<ReturnType<typeof cliente>>) {
  const listas: URLSearchParams[] = [];
  const envios: Envio[] = [];
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.get(`${BASE}/api/v1/clientes`, ({ request }) => {
      const parametros = new URL(request.url).searchParams;
      listas.push(parametros);
      const q = parametros.get('q')?.toLowerCase();
      const coinciden = q === undefined ? todos : todos.filter((c) => c.razonSocial.toLowerCase().includes(q) || c.ruc.includes(q));
      const limite = Number(parametros.get('limite') ?? coinciden.length);
      const desde = Number(parametros.get('antesDe') ?? 0);
      const cabeceras: Record<string, string> = {};
      if (desde + limite < coinciden.length) cabeceras['X-Siguiente'] = String(desde + limite);
      return HttpResponse.json(coinciden.slice(desde, desde + limite), { headers: cabeceras });
    }),
    http.get(`${BASE}/api/v1/clientes/1`, () => HttpResponse.json(todos[0])),
  );
  return { listas, envios };
}

function aceptar(envios: Envio[], metodo: 'post' | 'put', ruta: string, respuesta: () => Response) {
  servidor.use(
    http[metodo](`${BASE}/api/v1${ruta}`, async ({ request }) => {
      envios.push({ metodo: metodo.toUpperCase(), ruta, cuerpo: await request.json().catch(() => null) });
      return respuesta();
    }),
  );
}

const filasDeDatos = () => screen.getAllByRole('row').slice(1);
const nombresEnPantalla = () => filasDeDatos().map((fila) => within(fila).getByRole('rowheader').textContent);

describe('Clientes', () => {
  beforeEach(() => fingirPantalla(true));
  afterEach(() => vi.unstubAllGlobals());

  it('lista los clientes con limite, deuda, disponible y estado; «Clientes» esta en el menu', async () => {
    preparar('ADMIN', [
      cliente(1),
      cliente(2, { activo: false }),
      cliente(3, { estadoLinea: 'SUSPENDIDA' }),
      cliente(4, { estadoLinea: 'DESHABILITADA' }),
    ]);
    montar('/clientes');
    const tabla = await screen.findByRole('table', { name: 'Clientes' });
    expect(screen.getByRole('heading', { name: 'Clientes con crédito' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Clientes' })).toHaveAttribute('href', '/clientes');
    for (const columna of ['Cliente', 'RUC', 'Límite', 'Deuda', 'Disponible', 'Estado']) {
      expect(within(tabla).getByRole('columnheader', { name: columna })).toBeInTheDocument();
    }
    const fila = within(tabla).getByRole('rowheader', { name: /Transportes 1 SAC/ }).closest('tr')!;
    expect(within(fila).getByText('Av. Lima 1')).toBeInTheDocument();
    expect(within(fila).getByText('20100000001')).toBeInTheDocument();
    expect(within(fila).getByText('S/ 5,000.00')).toBeInTheDocument();
    expect(within(fila).getByText('S/ 1,250.50')).toBeInTheDocument();
    expect(within(fila).getByText('S/ 3,749.50')).toBeInTheDocument();
    expect(within(fila).getByText('Activo')).toBeInTheDocument();
    expect(within(fila).getByRole('link', { name: 'Línea de Transportes 1 SAC' })).toHaveAttribute('href', '/clientes/1/credito');
    expect(within(fila).getByRole('link', { name: 'Editar Transportes 1 SAC' })).toHaveAttribute('href', '/clientes/1');
    const fila2 = within(tabla).getByRole('rowheader', { name: /Transportes 2 SAC/ }).closest('tr')!;
    expect(within(fila2).getByText('Inactivo')).toBeInTheDocument();
    expect(within(tabla).getByText('Línea suspendida')).toBeInTheDocument();
    expect(within(tabla).getByText('Línea deshabilitada')).toBeInTheDocument();
  });

  it('buscar pone ?q= en la URL y vuelve a pedir desde la primera pagina', async () => {
    const api = preparar('ADMIN', [cliente(1), cliente(2), cliente(3)]);
    const enrutador = montar('/clientes');
    await screen.findByRole('rowheader', { name: /Transportes 3 SAC/ });
    expect(api.listas[0]!.get('limite')).toBe('50');
    expect(api.listas[0]!.get('q')).toBeNull();

    const usuario = userEvent.setup();
    await usuario.type(screen.getByRole('searchbox', { name: 'Buscar por RUC o razón social' }), ' Transportes 2 ');
    await usuario.click(screen.getByRole('button', { name: 'Buscar' }));

    await waitFor(() => expect(nombresEnPantalla()).toEqual(['Transportes 2 SAC' + 'Av. Lima 2']));
    expect(new URLSearchParams(enrutador.state.location.search).get('q')).toBe('Transportes 2');
    const ultima = api.listas.at(-1)!;
    expect(ultima.get('q')).toBe('Transportes 2');
    expect(ultima.get('antesDe')).toBeNull();
    expect(ultima.get('limite')).toBe('50');
  });

  it('pagina de 50 en 50 con el cursor X-Siguiente sin repetir filas; buscar despues parte de cero', async () => {
    const todos = Array.from({ length: 70 }, (_, i) => cliente(i + 1));
    const api = preparar('ADMIN', todos);
    montar('/clientes');
    await waitFor(() => expect(filasDeDatos()).toHaveLength(50));
    expect(api.listas[0]!.get('antesDe')).toBeNull();

    const usuario = userEvent.setup();
    await usuario.click(screen.getByRole('button', { name: 'Cargar 50 anteriores' }));
    await waitFor(() => expect(filasDeDatos()).toHaveLength(70));
    expect(api.listas[1]!.get('antesDe')).toBe('50');
    expect(api.listas[1]!.get('limite')).toBe('50');
    expect(new Set(nombresEnPantalla()).size).toBe(70);
    expect(screen.queryByRole('button', { name: 'Cargar 50 anteriores' })).not.toBeInTheDocument();

    await usuario.type(screen.getByRole('searchbox', { name: 'Buscar por RUC o razón social' }), 'Transportes 6');
    await usuario.click(screen.getByRole('button', { name: 'Buscar' }));
    // «Transportes 6» y «Transportes 60».. «Transportes 69»: 11 filas, ninguna repetida, desde el cursor inicial.
    await waitFor(() => expect(filasDeDatos()).toHaveLength(11));
    expect(new Set(nombresEnPantalla()).size).toBe(11);
    expect(api.listas.at(-1)!.get('antesDe')).toBeNull();
  });

  it('el administrador ve «Nuevo cliente» y «Editar»; el dueño no, pero si «Línea»', async () => {
    preparar('ADMIN', [cliente(1)]);
    montar('/clientes');
    expect(await screen.findByRole('link', { name: 'Nuevo cliente' })).toHaveAttribute('href', '/clientes/nuevo');
    expect(await screen.findByRole('link', { name: 'Editar Transportes 1 SAC' })).toBeInTheDocument();
  });

  it('el dueño ve la lista y «Línea», sin «Nuevo cliente» ni «Editar»', async () => {
    preparar('DUENO', [cliente(1)]);
    montar('/clientes');
    expect(await screen.findByRole('link', { name: 'Línea de Transportes 1 SAC' })).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Nuevo cliente' })).not.toBeInTheDocument();
    expect(screen.queryByRole('link', { name: /^Editar/ })).not.toBeInTheDocument();
  });

  it('sin clientes lo dice', async () => {
    preparar('ADMIN', []);
    montar('/clientes');
    expect(await screen.findByText('No hay clientes con crédito.')).toBeInTheDocument();
  });

  it('registrar: el RUC debe tener 11 digitos y no se envia nada; el limite viaja como texto con punto', async () => {
    const api = preparar('ADMIN', [cliente(1)]);
    aceptar(api.envios, 'post', '/clientes', () => HttpResponse.json(cliente(9, { razonSocial: 'Nueva SAC' }), { status: 201 }));
    const enrutador = montar('/clientes/nuevo');
    const usuario = userEvent.setup();
    await usuario.type(await screen.findByRole('textbox', { name: 'RUC' }), '2010');
    // El límite parte en 0 (sin crédito), como en Django.
    expect(screen.getByRole('textbox', { name: 'Límite de crédito (S/)' })).toHaveValue('0');
    await usuario.clear(screen.getByRole('textbox', { name: 'Límite de crédito (S/)' }));
    await usuario.type(screen.getByRole('textbox', { name: 'Límite de crédito (S/)' }), '1500,50');
    await usuario.click(screen.getByRole('button', { name: 'Registrar cliente' }));
    expect(await screen.findByText('El RUC tiene 11 dígitos.')).toBeInTheDocument();
    expect(api.envios).toEqual([]);

    await usuario.clear(screen.getByRole('textbox', { name: 'RUC' }));
    await usuario.type(screen.getByRole('textbox', { name: 'RUC' }), '20100000009');
    await usuario.type(screen.getByRole('textbox', { name: 'Teléfono' }), '987654321');
    await usuario.click(screen.getByRole('button', { name: 'Registrar cliente' }));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/clientes'));
    expect(api.envios).toEqual([{ metodo: 'POST', ruta: '/clientes', cuerpo: { ruc: '20100000009', telefono: '987654321', limiteCredito: '1500.50' } }]);
    expect(await screen.findByText('Nueva SAC guardado.')).toBeInTheDocument();
  });

  it('un limite mal escrito no se envia; un rechazo de la API se muestra tal cual', async () => {
    const api = preparar('ADMIN', [cliente(1)]);
    servidor.use(
      http.post(`${BASE}/api/v1/clientes`, () =>
        HttpResponse.json({ title: 'Conflict', detail: 'Ya existe un cliente con el RUC 20100000009' }, { status: 409 }),
      ),
    );
    montar('/clientes/nuevo');
    const usuario = userEvent.setup();
    await usuario.type(await screen.findByRole('textbox', { name: 'RUC' }), '20100000009');
    await usuario.clear(screen.getByRole('textbox', { name: 'Límite de crédito (S/)' }));
    await usuario.type(screen.getByRole('textbox', { name: 'Límite de crédito (S/)' }), '1,500');
    await usuario.click(screen.getByRole('button', { name: 'Registrar cliente' }));
    expect(await screen.findByText('Escribe el límite sin separador de miles, por ejemplo 1500.50')).toBeInTheDocument();
    expect(api.envios).toEqual([]);

    await usuario.clear(screen.getByRole('textbox', { name: 'Límite de crédito (S/)' }));
    await usuario.type(screen.getByRole('textbox', { name: 'Límite de crédito (S/)' }), '0');
    await usuario.click(screen.getByRole('button', { name: 'Registrar cliente' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Ya existe un cliente con el RUC 20100000009');
  });

  it('editar: carga el cliente y guarda razon social, limite como texto y estado; no pide el RUC', async () => {
    const api = preparar('ADMIN', [cliente(1)]);
    aceptar(api.envios, 'put', '/clientes/1', () => HttpResponse.json(cliente(1, { razonSocial: 'Transportes Uno SAC' })));
    const enrutador = montar('/clientes/1');
    const usuario = userEvent.setup();
    const razon = await screen.findByRole('textbox', { name: 'Razón social' });
    expect(razon).toHaveValue('Transportes 1 SAC');
    expect(screen.queryByRole('textbox', { name: 'RUC' })).not.toBeInTheDocument();
    await usuario.clear(razon);
    await usuario.type(razon, 'Transportes Uno SAC');
    await usuario.clear(screen.getByRole('textbox', { name: 'Límite de crédito (S/)' }));
    await usuario.type(screen.getByRole('textbox', { name: 'Límite de crédito (S/)' }), '7000');
    await usuario.click(screen.getByRole('checkbox', { name: 'Activo' }));
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/clientes'));
    expect(api.envios).toEqual([
      {
        metodo: 'PUT',
        ruta: '/clientes/1',
        cuerpo: {
          razonSocial: 'Transportes Uno SAC',
          direccion: 'Av. Lima 1',
          telefono: '987654321',
          email: 't1@correo.pe',
          limiteCredito: '7000',
          activo: false,
        },
      },
    ]);
  });

  it('el dueño no puede registrar ni editar: ve el aviso y no se pide el cliente', async () => {
    preparar('DUENO', [cliente(1)]);
    montar('/clientes/1');
    expect(await screen.findByText('Solo el administrador puede registrar o editar clientes.')).toBeInTheDocument();
    expect(screen.queryByRole('textbox', { name: 'Razón social' })).not.toBeInTheDocument();
  });

  it('«Línea» y «Editar» conservan la busqueda ?q=', async () => {
    preparar('ADMIN', [cliente(1)]);
    montar('/clientes?q=Transportes');
    expect(await screen.findByRole('link', { name: 'Línea de Transportes 1 SAC' })).toHaveAttribute('href', '/clientes/1/credito?q=Transportes');
    expect(screen.getByRole('link', { name: 'Editar Transportes 1 SAC' })).toHaveAttribute('href', '/clientes/1?q=Transportes');
  });

  it('«Reintentar» tras un fallo de la siguiente parte pide esa parte; tras un fallo del refresco vuelve a pedir desde el principio', async () => {
    const todos = Array.from({ length: 70 }, (_, i) => cliente(i + 1));
    const api = preparar('ADMIN', todos);
    montar('/clientes');
    await waitFor(() => expect(filasDeDatos()).toHaveLength(50));
    // La siguiente parte falla una vez.
    let fallar = true;
    servidor.use(
      http.get(`${BASE}/api/v1/clientes`, ({ request }) => {
        const parametros = new URL(request.url).searchParams;
        api.listas.push(parametros);
        const desde = Number(parametros.get('antesDe') ?? 0);
        if (fallar && desde > 0) return HttpResponse.json({ title: 'Error', detail: 'Sin conexión con la base' }, { status: 500 });
        const cabeceras: Record<string, string> = desde + 50 < 70 ? { 'X-Siguiente': String(desde + 50) } : {};
        return HttpResponse.json(todos.slice(desde, desde + 50), { headers: cabeceras });
      }),
    );
    const usuario = userEvent.setup();
    await usuario.click(screen.getByRole('button', { name: 'Cargar 50 anteriores' }));
    expect(await screen.findByRole('alert', {}, { timeout: 4000 })).toHaveTextContent('Sin conexión con la base');
    fallar = false;
    const antes = api.listas.length;
    await usuario.click(screen.getByRole('button', { name: 'Reintentar' }));
    await waitFor(() => expect(filasDeDatos()).toHaveLength(70));
    expect(api.listas.slice(antes).every((p) => p.get('antesDe') === '50')).toBe(true);

    // Ahora falla el refresco (otra pestana cambio algo): «Reintentar» repite el refresco, no pide mas filas.
    fallar = false;
    let fallaElRefresco = true;
    servidor.use(
      http.get(`${BASE}/api/v1/clientes`, ({ request }) => {
        api.listas.push(new URL(request.url).searchParams);
        if (fallaElRefresco) return HttpResponse.json({ title: 'Error', detail: 'Refresco caído' }, { status: 500 });
        return HttpResponse.json(todos.slice(0, 50), { headers: { 'X-Siguiente': '50' } });
      }),
    );
    await usuario.click(screen.getByRole('link', { name: 'Editar Transportes 1 SAC' }));
    servidor.use(http.put(`${BASE}/api/v1/clientes/1`, () => HttpResponse.json(todos[0])));
    await usuario.click(await screen.findByRole('button', { name: 'Guardar' }));
    // La consulta reintenta una vez (con espera) antes de dar el error.
    expect(await screen.findByText('Refresco caído', {}, { timeout: 4000 })).toBeInTheDocument();
    fallaElRefresco = false;
    const antesDelRefresco = api.listas.length;
    await usuario.click(screen.getByRole('button', { name: 'Reintentar' }));
    await waitFor(() => expect(api.listas.length).toBeGreaterThan(antesDelRefresco));
    // El refresco parte de la primera parte (sin cursor).
    expect(api.listas[antesDelRefresco]!.get('antesDe')).toBeNull();
  });
});

import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, catalogoDeEstaciones, estacionesVacias, FuenteFalsa, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

function producto(sobrescribir: Record<string, unknown> = {}) {
  return {
    id: 5,
    codigo: 'G90',
    nombre: 'Gasohol 90',
    tipo: 'COMBUSTIBLE',
    unidad: 'GAL',
    activo: true,
    precioVigente: 16.9,
    combustible: 'GASOHOL_REGULAR',
    nombreCorto: 'Regular',
    // Registrado hace dos días: no es una corrección reciente.
    creadoEn: '2026-11-21T10:00:00Z',
    ...sobrescribir,
  };
}

const HISTORIAL = [
  { precio: 16.9, vigenteDesde: '2026-11-22T15:00:00Z', vigenteHasta: null, vigente: true },
  { precio: 16.5, vigenteDesde: '2026-11-10T15:00:00Z', vigenteHasta: '2026-11-22T15:00:00Z', vigente: false },
  { precio: 16, vigenteDesde: '2026-10-01T15:00:00Z', vigenteHasta: '2026-11-10T15:00:00Z', vigente: false },
];

const POR_ESTACION = [
  { estacionId: 1, estacionCodigo: 'E01', estacionNombre: 'Estación principal', precio: 17.33, vigenteDesde: '2026-11-25T05:00:00Z', origen: 'ESTACION' },
  { estacionId: 2, estacionCodigo: 'E02', estacionNombre: 'Sede Norte', precio: 16.9, vigenteDesde: '2026-11-22T15:00:00Z', origen: 'EMPRESA' },
];

const CATALOGO = [
  ['GLP', 'GLP', 'GLP', 'M3', 'A', true],
  ['GASOHOL_REGULAR', 'Gasohol Regular', 'Regular', 'GAL', 'B', true],
  ['GASOHOL_PREMIUM', 'Gasohol Premium', 'Premium', 'GAL', 'C', true],
  ['GNV', 'GNV', 'GNV', 'M3', 'D', true],
  ['DIESEL_B5_S50', 'Diésel B5 S-50', 'Diésel', 'GAL', 'E', true],
  ['GASOLINA_REGULAR', 'Gasolina Regular', 'Gasolina Regular', 'GAL', 'F', false],
  ['GASOLINA_PREMIUM', 'Gasolina Premium', 'Gasolina Premium', 'GAL', 'G', false],
  ['DIESEL_B5_S50_ADITIVADO', 'Diésel B5 S-50 Aditivado', 'Diésel Plus', 'GAL', 'M', false],
].map(([clave, nombre, nombreCorto, unidad, letraRamal, habilitado], i) => ({
  clave,
  codigo: `00${i + 1}`,
  nombre,
  nombreCorto,
  unidad,
  letraRamal,
  habilitado,
  ...(habilitado === true && { productoId: 100 + i }),
}));

const CATALOGO_LLENO = CATALOGO.map((c) => ({ ...c, habilitado: true }));

type Envio = { metodo: string; ruta: string; cuerpo: unknown };

function preparar(rol = 'ADMIN', unico = producto(), enVivo = false, catalogo: unknown[] = CATALOGO) {
  const envios: Envio[] = [];
  const pedidos = { lista: [] as URLSearchParams[], detalle: 0 };
  const lista = [
    producto(),
    producto({ id: 6, codigo: 'D2', nombre: 'Diésel B5', precioVigente: null, activo: false }),
    producto({ id: 7, codigo: 'AGUA', nombre: 'Agua 500 ml', tipo: 'TIENDA', unidad: 'UND', precioVigente: 2.5 }),
  ];
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () =>
      enVivo ? HttpResponse.json({ ticket: 't' }) : new HttpResponse(null, { status: 503 }),
    ),
    http.get(`${BASE}/api/v1/productos`, ({ request }) => {
      const parametros = new URL(request.url).searchParams;
      pedidos.lista.push(parametros);
      const tipo = parametros.get('tipo');
      return HttpResponse.json(tipo === null ? lista : lista.filter((p) => p.tipo === tipo));
    }),
    http.get(`${BASE}/api/v1/combustibles/catalogo`, () => HttpResponse.json(catalogo)),
    http.get(`${BASE}/api/v1/productos/5`, () => {
      pedidos.detalle += 1;
      return HttpResponse.json(unico);
    }),
    http.get(`${BASE}/api/v1/productos/5/precios`, () => HttpResponse.json(HISTORIAL)),
    http.get(`${BASE}/api/v1/productos/5/precios-por-estacion`, () => HttpResponse.json(POR_ESTACION)),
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

describe('Combustibles', () => {
  beforeEach(() => {
    fingirPantalla(true);
    FuenteFalsa.todas = [];
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('lista todos los productos con su precio vigente y «Sin precio»; el menu la ofrece', async () => {
    const { pedidos } = preparar();
    montar('/combustibles');
    expect(await screen.findByRole('heading', { level: 1, name: 'Combustibles y precios' })).toBeInTheDocument();
    const fila = (await screen.findByRole('rowheader', { name: 'G90' })).closest('tr')!;
    expect(within(fila).getByText('Gasohol 90')).toBeInTheDocument();
    expect(within(fila).getByText('Combustible')).toBeInTheDocument();
    expect(within(fila).getByText('gal')).toBeInTheDocument();
    expect(within(fila).getByText('S/ 16.90')).toBeInTheDocument();
    const sinPrecio = screen.getByRole('rowheader', { name: 'D2' }).closest('tr')!;
    expect(within(sinPrecio).getByText('Sin precio')).toBeInTheDocument();
    expect(within(sinPrecio).getByText('Inactivo')).toBeInTheDocument();
    expect(within(screen.getByRole('rowheader', { name: 'AGUA' }).closest('tr')!).getByText('Tienda')).toBeInTheDocument();
    expect(pedidos.lista[0]!.get('tipo')).toBeNull();
    expect(pedidos.lista[0]!.get('soloActivos')).toBe('false');
    expect(screen.getByRole('link', { name: 'Combustibles' })).toHaveAttribute('aria-current', 'page');
    expect(screen.getByRole('link', { name: 'G90' })).toHaveAttribute('href', '/combustibles/5');
    expect(screen.getByRole('link', { name: 'Nuevo producto' })).toHaveAttribute('href', '/combustibles/nuevo');
  });

  it('el tipo se aplica con «Filtrar» y queda en la URL', async () => {
    const { pedidos } = preparar();
    const enrutador = montar('/combustibles');
    await screen.findByRole('rowheader', { name: 'AGUA' });
    const usuario = userEvent.setup();
    await usuario.selectOptions(screen.getByLabelText('Tipo'), 'TIENDA');
    // Cambiar el control no filtra todavía.
    expect(pedidos.lista).toHaveLength(1);
    await usuario.click(screen.getByRole('button', { name: 'Filtrar' }));
    await waitFor(() => expect(pedidos.lista.some((p) => p.get('tipo') === 'TIENDA')).toBe(true));
    expect(enrutador.state.location.search).toBe('?tipo=TIENDA');
    await waitFor(() => expect(screen.queryByRole('rowheader', { name: 'G90' })).not.toBeInTheDocument());
    expect(screen.getByRole('rowheader', { name: 'AGUA' })).toBeInTheDocument();
  });

  it('el DUENO ve la lista sin «Nuevo producto»', async () => {
    preparar('DUENO');
    montar('/combustibles');
    await screen.findByRole('rowheader', { name: 'G90' });
    expect(screen.queryByRole('link', { name: 'Nuevo producto' })).not.toBeInTheDocument();
  });

  it('el aviso en vivo «precio» vuelve a pedir la lista', async () => {
    vi.stubGlobal('EventSource', FuenteFalsa);
    const { pedidos } = preparar('ADMIN', producto(), true);
    montar('/combustibles');
    await screen.findByRole('rowheader', { name: 'G90' });
    await waitFor(() => expect(FuenteFalsa.todas).toHaveLength(1));
    FuenteFalsa.todas[0]!.emitir('open');
    expect(await screen.findByText('En vivo')).toBeInTheDocument();
    await waitFor(() => expect(pedidos.lista.length).toBeGreaterThanOrEqual(1));
    const antes = pedidos.lista.length;
    vi.useFakeTimers({ toFake: ['Date'], now: Date.now() + 6000 });
    FuenteFalsa.todas[0]!.emitir('precio');
    await waitFor(() => expect(pedidos.lista.length).toBeGreaterThan(antes));
  });
});

describe('Detalle de un producto', () => {
  beforeEach(() => {
    fingirPantalla(true);
    FuenteFalsa.todas = [];
  });
  afterEach(() => vi.unstubAllGlobals());

  it('muestra el precio vigente, los datos y el historial de 3 precios', async () => {
    preparar();
    montar('/combustibles/5');
    expect(await screen.findByRole('heading', { level: 1, name: 'G90 · Gasohol 90' })).toBeInTheDocument();
    expect(screen.getByText('S/ 16.90')).toBeInTheDocument();
    expect(screen.getByText('por gal')).toBeInTheDocument();
    const historial = within(await screen.findByRole('table', { name: 'Historial de precios' }));
    await waitFor(() => expect(historial.getAllByRole('row')).toHaveLength(4));
    expect(historial.getByText('S/ 16.50')).toBeInTheDocument();
    expect(historial.getByText('S/ 16.00')).toBeInTheDocument();
    expect(historial.getByText('Vigente')).toBeInTheDocument();
    expect(historial.getAllByText('—')).toHaveLength(1);
    expect(screen.getByText('El nombre, el código y la unidad salen del catálogo y no se editan.')).toBeInTheDocument();
  });

  it('muestra el precio por estación en solo lectura, con su origen', async () => {
    preparar();
    montar('/combustibles/5');
    const tabla = within(await screen.findByRole('table', { name: 'Precio por estación' }));
    await waitFor(() => expect(tabla.getAllByRole('row')).toHaveLength(3));
    const principal = tabla.getByRole('rowheader', { name: 'E01 · Estación principal' }).closest('tr')!;
    expect(within(principal).getByText('S/ 17.33')).toBeInTheDocument();
    expect(within(principal).getByText('Propio')).toBeInTheDocument();
    const norte = tabla.getByRole('rowheader', { name: 'E02 · Sede Norte' }).closest('tr')!;
    expect(within(norte).getByText('S/ 16.90')).toBeInTheDocument();
    expect(within(norte).getByText('Empresa')).toBeInTheDocument();
    expect(screen.getByText(/Solo lectura: estas estaciones cobran el precio que publica ms-precios/)).toBeInTheDocument();
    // solo lectura: ningún botón de edición dentro de la tarjeta
    const tarjeta = screen.getByRole('heading', { name: 'Precio por estación' }).closest('section')!;
    expect(within(tarjeta).queryByRole('button', { name: /Cambiar|Editar|Guardar/ })).not.toBeInTheDocument();
  });

  it('si todas las estaciones cobran su precio propio, no se ofrece «Cambiar precio» y se explica por qué', async () => {
    preparar();
    servidor.use(http.get(`${BASE}/api/v1/productos/5/precios-por-estacion`, () => HttpResponse.json([POR_ESTACION[0]])));
    montar('/combustibles/5');
    expect(await screen.findByText('Lo publica el centro: no se cambia desde aquí.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Cambiar precio' })).not.toBeInTheDocument();
  });

  it('al administrador no se le ofrece «Cambiar precio»: lo cambia el dueño', async () => {
    preparar();
    montar('/combustibles/5');
    expect(await screen.findByText('El precio lo cambia el dueño.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Cambiar precio' })).not.toBeInTheDocument();
  });

  it('si alguna estación cobra el precio de la empresa, «Cambiar precio» sigue disponible para el dueño', async () => {
    preparar('DUENO');
    montar('/combustibles/5');
    expect(await screen.findByRole('rowheader', { name: 'E02 · Sede Norte' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Cambiar precio' })).toBeInTheDocument();
    expect(screen.queryByText('Lo publica el centro: no se cambia desde aquí.')).not.toBeInTheDocument();
  });

  it('si no se pudo cargar el precio por estación lo dice y ofrece reintentar', async () => {
    preparar();
    servidor.use(http.get(`${BASE}/api/v1/productos/5/precios-por-estacion`, () => HttpResponse.json({ title: 'Acceso denegado', detail: 'Sin permiso' }, { status: 403 })));
    montar('/combustibles/5');
    expect(await screen.findByText('Sin permiso')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Reintentar' })).toBeInTheDocument();
  });

  it('con ms-precios activo el cambio manual da 409 y el mensaje de la API se ve claro', async () => {
    const { envios } = preparar('DUENO');
    aceptar(envios, 'put', '/productos/5/precio', () =>
      HttpResponse.json({ title: 'Operación bloqueada', detail: 'Los precios los publica ms-precios' }, { status: 409 }),
    );
    montar('/combustibles/5');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Cambiar precio' }));
    const dialogo = await screen.findByRole('dialog');
    await usuario.type(within(dialogo).getByLabelText('Nuevo precio (S/)'), '17');
    await usuario.click(within(dialogo).getByRole('button', { name: 'Guardar precio' }));
    expect(await within(dialogo).findByRole('alert')).toHaveTextContent('Los precios los publica ms-precios');
  });

  it('cambiar precio valida lo escrito, envia texto con dos decimales y avisa con la respuesta', async () => {
    const { envios, pedidos } = preparar('DUENO');
    aceptar(envios, 'put', '/productos/5/precio', () => HttpResponse.json(producto({ precioVigente: 16.9 })));
    montar('/combustibles/5');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Cambiar precio' }));
    const dialogo = await screen.findByRole('dialog', { name: 'Cambiar precio de Gasohol 90' });
    const campo = within(dialogo).getByLabelText('Nuevo precio (S/)');
    const guardar = within(dialogo).getByRole('button', { name: 'Guardar precio' });

    for (const [escrito, mensaje] of [
      ['', /Escribe el precio con números/],
      ['0', /mayor que 0/],
      ['16.905', /Hasta 6 enteros y 2 decimales/],
    ] as const) {
      await usuario.clear(campo);
      if (escrito !== '') await usuario.type(campo, escrito);
      await usuario.click(guardar);
      expect(await within(dialogo).findByText(mensaje)).toBeInTheDocument();
      expect(campo).toHaveAttribute('aria-invalid', 'true');
    }
    expect(envios).toHaveLength(0);

    const antes = pedidos.detalle;
    await usuario.clear(campo);
    await usuario.type(campo, '16,9');
    await usuario.click(guardar);
    expect(await screen.findByText('Gasohol 90: nuevo precio S/ 16.90 por gal.')).toBeInTheDocument();
    expect(envios).toEqual([{ metodo: 'PUT', ruta: '/productos/5/precio', cuerpo: { precio: '16.90' } }]);
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    // El detalle se vuelve a pedir tras el cambio.
    await waitFor(() => expect(pedidos.detalle).toBeGreaterThan(antes));
  });

  it('un rechazo de la API al cambiar el precio se ve en el dialogo', async () => {
    const { envios } = preparar('DUENO');
    aceptar(envios, 'put', '/productos/5/precio', () =>
      HttpResponse.json({ title: 'Solicitud inválida', detail: 'El precio debe ser mayor que 0' }, { status: 422 }),
    );
    montar('/combustibles/5');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Cambiar precio' }));
    const dialogo = await screen.findByRole('dialog');
    await usuario.type(within(dialogo).getByLabelText('Nuevo precio (S/)'), '17');
    await usuario.click(within(dialogo).getByRole('button', { name: 'Guardar precio' }));
    expect(await within(dialogo).findByRole('alert')).toHaveTextContent('El precio debe ser mayor que 0');
    expect(screen.getByRole('dialog')).toBeInTheDocument();
  });

  it('el DUENO cambia el precio pero no ve los datos editables ni «Eliminar»', async () => {
    const { envios } = preparar('DUENO');
    aceptar(envios, 'put', '/productos/5/precio', () => HttpResponse.json(producto({ precioVigente: 17 })));
    montar('/combustibles/5');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Cambiar precio' }));
    expect(screen.queryByRole('heading', { name: 'Datos del producto' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^Editar/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^Eliminar/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Guardar' })).not.toBeInTheDocument();
    const dialogo = await screen.findByRole('dialog');
    await usuario.type(within(dialogo).getByLabelText('Nuevo precio (S/)'), '17');
    await usuario.click(within(dialogo).getByRole('button', { name: 'Guardar precio' }));
    await waitFor(() => expect(envios).toHaveLength(1));
    expect(envios[0]!.cuerpo).toEqual({ precio: '17.00' });
  });

  it('el detalle de un combustible con clave no deja editar nombre, código ni unidad: solo «Activo»', async () => {
    const { envios } = preparar();
    aceptar(envios, 'put', '/productos/5', () => HttpResponse.json(producto()));
    montar('/combustibles/5');
    const usuario = userEvent.setup();
    await screen.findByRole('heading', { name: 'Datos del producto' });
    expect(screen.queryByLabelText('Nombre')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Código')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Unidad')).not.toBeInTheDocument();
    const datos = screen.getByRole('form', { name: 'Datos del producto' });
    expect(within(datos).getByText('Gasohol 90')).toBeInTheDocument();
    expect(within(datos).getByText('G90')).toBeInTheDocument();
    expect(within(datos).getByText('gal')).toBeInTheDocument();
    expect(screen.queryByText(/Sin estandarizar/)).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Enlazar con el catálogo' })).not.toBeInTheDocument();
    await usuario.click(screen.getByLabelText('Activo'));
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    expect(await screen.findByText('Producto actualizado.')).toBeInTheDocument();
    expect(envios[0]).toEqual({ metodo: 'PUT', ruta: '/productos/5', cuerpo: { nombre: 'Gasohol 90', activo: false } });
  });

  it('el historial muestra «—» en «Hasta» del precio vigente (la API manda null), no 1969', async () => {
    preparar();
    montar('/combustibles/5');
    const tabla = within(await screen.findByRole('table', { name: 'Historial de precios' }));
    const vigente = (await tabla.findByText('S/ 16.90')).closest('tr')!;
    expect(within(vigente).getByText('—')).toBeInTheDocument();
    expect(vigente).not.toHaveTextContent('1969');
    expect(vigente).not.toHaveTextContent('Sin dato');
  });

  it('un producto con precio null muestra «Todavia no tiene precio» en el detalle', async () => {
    preparar('ADMIN', producto({ precioVigente: null }));
    montar('/combustibles/5');
    expect(await screen.findByText('Todavía no tiene precio.')).toBeInTheDocument();
  });

  it('«Activo» sigue al producto cuando cambia en el servidor y no se editó (otro administrador)', async () => {
    // Enlazar con el catálogo vuelve a pedir el producto: mientras tanto otro administrador lo desactivó.
    const sinClave = { combustible: undefined, nombreCorto: undefined };
    const { envios } = preparar('ADMIN', producto(sinClave));
    let actual = producto(sinClave);
    servidor.use(http.get(`${BASE}/api/v1/productos/5`, () => HttpResponse.json(actual)));
    aceptar(envios, 'put', '/productos/5', () => {
      actual = producto({ activo: false });
      return HttpResponse.json(actual);
    });
    montar('/combustibles/5');
    const usuario = userEvent.setup();
    expect(await screen.findByLabelText('Activo')).toBeChecked();
    await usuario.selectOptions(await screen.findByLabelText('Combustible'), 'GASOLINA_REGULAR');
    await usuario.click(screen.getByRole('button', { name: 'Enlazar con el catálogo' }));
    await waitFor(() => expect(screen.getByLabelText('Activo')).not.toBeChecked());
  });

  it('el aviso con el que se llega al detalle se limpia del historial del navegador', async () => {
    preparar();
    const enrutador = montar('/combustibles/5', undefined, { aviso: 'Producto G90 registrado.' });
    expect(await screen.findByText('Producto G90 registrado.')).toBeInTheDocument();
    await waitFor(() => expect(enrutador.state.location.state).toBeNull());
    expect(screen.getByText('Producto G90 registrado.')).toBeInTheDocument();
  });

  it('un producto de tienda recien registrado deja corregir el codigo y la unidad; solo viaja lo que cambio', async () => {
    const { envios } = preparar(
      'ADMIN',
      producto({ tipo: 'TIENDA', combustible: undefined, nombreCorto: undefined, creadoEn: new Date().toISOString() }),
    );
    aceptar(envios, 'put', '/productos/5', () => HttpResponse.json(producto()));
    montar('/combustibles/5');
    const usuario = userEvent.setup();
    const codigo = await screen.findByLabelText('Código');
    await usuario.clear(codigo);
    await usuario.type(codigo, 'G90-A');
    const nombre = screen.getByLabelText('Nombre');
    await usuario.clear(nombre);
    await usuario.type(nombre, 'Gasohol 90 Plus');
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    await waitFor(() => expect(envios).toHaveLength(1));
    expect(envios[0]!.cuerpo).toEqual({ nombre: 'Gasohol 90 Plus', activo: true, codigo: 'G90-A' });
  });

  it('un combustible sin clave muestra «Sin estandarizar: no recibe precios automáticos» y permite enlazarlo', async () => {
    const { envios } = preparar('ADMIN', producto({ combustible: undefined, nombreCorto: undefined }));
    aceptar(envios, 'put', '/productos/5', () => HttpResponse.json(producto()));
    montar('/combustibles/5');
    const usuario = userEvent.setup();
    expect(await screen.findByText('Sin estandarizar: no recibe precios automáticos')).toBeInTheDocument();
    const lista = await screen.findByLabelText('Combustible');
    expect(within(lista).getAllByRole('option')).toHaveLength(4);
    await usuario.click(screen.getByRole('button', { name: 'Enlazar con el catálogo' }));
    expect(await screen.findByText('Elige el combustible del catálogo')).toBeInTheDocument();
    expect(envios).toHaveLength(0);
    await usuario.selectOptions(lista, 'GASOLINA_REGULAR');
    await usuario.click(screen.getByRole('button', { name: 'Enlazar con el catálogo' }));
    await waitFor(() => expect(envios).toHaveLength(1));
    expect(envios[0]).toEqual({
      metodo: 'PUT',
      ruta: '/productos/5',
      cuerpo: { nombre: 'Gasohol 90', activo: true, combustible: 'GASOLINA_REGULAR' },
    });
    expect(await screen.findByText('Producto enlazado con el catálogo.')).toBeInTheDocument();
  });

  it('si enlazar da 409 o 422 muestra el mensaje de la API', async () => {
    const { envios } = preparar('ADMIN', producto({ combustible: undefined, nombreCorto: undefined }));
    aceptar(envios, 'put', '/productos/5', () =>
      HttpResponse.json({ title: 'Conflicto', detail: 'Gasolina Regular ya está habilitado' }, { status: 409 }),
    );
    montar('/combustibles/5');
    const usuario = userEvent.setup();
    await usuario.selectOptions(await screen.findByLabelText('Combustible'), 'GASOLINA_REGULAR');
    await usuario.click(screen.getByRole('button', { name: 'Enlazar con el catálogo' }));
    expect(await screen.findByText('Gasolina Regular ya está habilitado')).toBeInTheDocument();
  });

  it('eliminar pide confirmacion; un 409 se muestra y el producto sigue ahi', async () => {
    const { envios } = preparar();
    aceptar(envios, 'delete', '/productos/5', () =>
      HttpResponse.json({ title: 'Conflicto', detail: 'El producto G90 tiene movimientos' }, { status: 409 }),
    );
    const enrutador = montar('/combustibles/5');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Eliminar G90' }));
    const dialogo = await screen.findByRole('dialog', { name: 'Eliminar G90' });
    expect(within(dialogo).getByText(/¿Eliminar el producto G90\?/)).toBeInTheDocument();
    await usuario.click(within(dialogo).getByRole('button', { name: 'Sí, eliminar' }));
    expect(await within(dialogo).findByRole('alert')).toHaveTextContent('El producto G90 tiene movimientos');
    expect(enrutador.state.location.pathname).toBe('/combustibles/5');
  });

  it('un producto que no existe dice «No encontramos ese producto»', async () => {
    preparar();
    servidor.use(
      http.get(`${BASE}/api/v1/productos/99`, () => HttpResponse.json({ title: 'No encontrado', detail: 'No existe' }, { status: 404 })),
    );
    montar('/combustibles/99');
    expect(await screen.findByText('No encontramos ese producto')).toBeInTheDocument();
  });
});

describe('Nuevo producto', () => {
  beforeEach(() => fingirPantalla(true));
  afterEach(() => vi.unstubAllGlobals());

  it('al elegir Combustible muestra solo los no habilitados del catálogo', async () => {
    preparar();
    montar('/combustibles/nuevo');
    const lista = await screen.findByLabelText('Combustible');
    await waitFor(() => expect(within(lista).getAllByRole('option').map((o) => o.textContent)).toEqual([
      'Elige un combustible',
      'Gasolina Regular',
      'Gasolina Premium',
      'Diésel B5 S-50 Aditivado',
    ]));
    expect(within(lista).getByRole('option', { name: 'Gasolina Regular' })).toBeInTheDocument();
    expect(within(lista).queryByRole('option', { name: 'Gasohol Regular' })).not.toBeInTheDocument();
  });

  it('muestra unidad, código y letra del elegido en solo lectura y no pide nombre, código ni precio', async () => {
    preparar();
    montar('/combustibles/nuevo');
    const usuario = userEvent.setup();
    await usuario.selectOptions(await screen.findByLabelText('Combustible'), 'DIESEL_B5_S50_ADITIVADO');
    const resumen = screen.getByRole('group', { name: 'Datos del catálogo' });
    expect(within(resumen).getByText('gal')).toBeInTheDocument();
    expect(within(resumen).getByText('008')).toBeInTheDocument();
    expect(within(resumen).getByText('M')).toBeInTheDocument();
    expect(screen.queryByLabelText('Nombre')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Código')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Precio inicial (S/)')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Letra de ramal')).not.toBeInTheDocument();
  });

  it('envía {tipo: "COMBUSTIBLE", combustible: "GASOLINA_REGULAR"} y nada más, y abre el detalle con el aviso', async () => {
    const { envios } = preparar();
    aceptar(envios, 'post', '/productos', () => HttpResponse.json(producto({ id: 5, codigo: '006' }), { status: 201 }));
    const enrutador = montar('/combustibles/nuevo');
    const usuario = userEvent.setup();
    await usuario.selectOptions(await screen.findByLabelText('Combustible'), 'GASOLINA_REGULAR');
    await usuario.click(screen.getByRole('button', { name: 'Registrar producto' }));
    await waitFor(() => expect(envios).toHaveLength(1));
    expect(envios[0]).toEqual({ metodo: 'POST', ruta: '/productos', cuerpo: { tipo: 'COMBUSTIBLE', combustible: 'GASOLINA_REGULAR' } });
    expect(await screen.findByText('Producto 006 registrado.')).toBeInTheDocument();
    expect(enrutador.state.location.pathname).toBe('/combustibles/5');
  });

  it('sin elegir combustible lo pide y no envía', async () => {
    const { envios } = preparar();
    montar('/combustibles/nuevo');
    const usuario = userEvent.setup();
    await screen.findByLabelText('Combustible');
    await usuario.click(screen.getByRole('button', { name: 'Registrar producto' }));
    expect(await screen.findByText('Elige el combustible del catálogo')).toBeInTheDocument();
    expect(envios).toHaveLength(0);
  });

  it('si no queda ninguno, dice «Todos los combustibles del catálogo ya están habilitados» y no deja guardar', async () => {
    preparar('ADMIN', producto(), false, CATALOGO_LLENO);
    montar('/combustibles/nuevo');
    expect(await screen.findByText('Todos los combustibles del catálogo ya están habilitados')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Registrar producto' })).toBeDisabled();
  });

  it('tipo Tienda conserva el formulario de código, nombre y precio', async () => {
    const { envios } = preparar();
    aceptar(envios, 'post', '/productos', () => HttpResponse.json(producto({ id: 5 }), { status: 201 }));
    montar('/combustibles/nuevo');
    const usuario = userEvent.setup();
    await usuario.selectOptions(await screen.findByLabelText('Tipo'), 'TIENDA');
    expect(screen.queryByLabelText('Combustible')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Letra de ramal')).not.toBeInTheDocument();
    await usuario.click(screen.getByRole('button', { name: 'Registrar producto' }));
    expect(await screen.findByText('Solo letras, números y guion.')).toBeInTheDocument();
    expect(screen.getByText('El nombre es obligatorio')).toBeInTheDocument();
    await usuario.type(screen.getByLabelText('Código'), 'AGUA');
    await usuario.type(screen.getByLabelText('Nombre'), 'Agua 500 ml');
    await usuario.type(screen.getByLabelText('Precio inicial (S/)'), '2,5');
    await usuario.selectOptions(screen.getByLabelText('Unidad'), 'UND');
    await usuario.click(screen.getByRole('button', { name: 'Registrar producto' }));
    await waitFor(() => expect(envios).toHaveLength(1));
    expect(envios[0]!.cuerpo).toEqual({ codigo: 'AGUA', nombre: 'Agua 500 ml', tipo: 'TIENDA', unidad: 'UND', precio: '2.50' });
  });

  it('muestra el 409 de la API tal cual (p. ej. «Gasolina Regular ya está habilitado»)', async () => {
    const { envios } = preparar();
    aceptar(envios, 'post', '/productos', () =>
      HttpResponse.json({ title: 'Conflicto', detail: 'Gasolina Regular ya está habilitado' }, { status: 409 }),
    );
    const enrutador = montar('/combustibles/nuevo');
    const usuario = userEvent.setup();
    await usuario.selectOptions(await screen.findByLabelText('Combustible'), 'GASOLINA_REGULAR');
    await usuario.click(screen.getByRole('button', { name: 'Registrar producto' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Gasolina Regular ya está habilitado');
    expect(enrutador.state.location.pathname).toBe('/combustibles/nuevo');
  });

  it('un 400 con errores.combustible se muestra junto al campo', async () => {
    const { envios } = preparar();
    aceptar(envios, 'post', '/productos', () =>
      HttpResponse.json(
        { title: 'Solicitud inválida', detail: 'Revisa los campos marcados', errores: { combustible: 'Elige el combustible del catálogo' } },
        { status: 400 },
      ),
    );
    montar('/combustibles/nuevo');
    const usuario = userEvent.setup();
    await usuario.selectOptions(await screen.findByLabelText('Combustible'), 'GASOLINA_REGULAR');
    await usuario.click(screen.getByRole('button', { name: 'Registrar producto' }));
    expect(await screen.findByText('Elige el combustible del catálogo')).toBeInTheDocument();
  });

  it('el DUENO no puede registrar productos', async () => {
    preparar('DUENO');
    montar('/combustibles/nuevo');
    expect(await screen.findByText('Solo el administrador puede registrar productos.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Registrar producto' })).not.toBeInTheDocument();
  });
});

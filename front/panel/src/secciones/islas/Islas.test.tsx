import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

function manguera(numero: number, sobrescribir: Record<string, unknown> = {}) {
  return {
    id: 100 + numero,
    numero,
    codigo: `M-${numero}-1`,
    activo: true,
    ramalId: 50 + numero,
    ramalCodigo: `P-R-${numero}`,
    tanqueCodigo: 'TQ-01',
    productoNombre: 'Gasohol 90',
    ...sobrescribir,
  };
}

function isla(sobrescribir: Record<string, unknown> = {}) {
  return {
    id: 1,
    estacionId: 1,
    codigo: 'I-01',
    nombre: 'Isla 1',
    numero: 1,
    activo: true,
    creadoEn: '2026-11-22T10:00:00Z',
    surtidores: [
      { id: 10, numero: 1, codigo: 'S1-I1', activo: true, mangueras: [manguera(1), manguera(2)] },
      {
        id: 11,
        numero: 2,
        codigo: 'S2-I1',
        activo: true,
        mangueras: [7, 8, 9, 10, 11, 12].map((n) => manguera(n)),
      },
    ],
    ...sobrescribir,
  };
}

const RAMALES = [
  { id: 80, codigo: 'D-R-1', tanqueCodigo: 'TQ-02', productoNombre: 'Diésel' },
  { id: 81, codigo: 'D-R-2', tanqueCodigo: 'TQ-02', productoNombre: 'Diésel' },
];

type Estado = { islas: unknown[]; gets: number; ramalesPedidos: number; envios: Array<{ metodo: string; ruta: string; cuerpo: unknown }> };

function preparar(rol = 'ADMIN', islas: unknown[] = [isla()]): Estado {
  const estado: Estado = { islas, gets: 0, ramalesPedidos: 0, envios: [] };
  estacionesVacias();
  catalogoDeEstaciones();
  const registrar = (metodo: string) => async ({ request }: { request: Request }) => {
    estado.envios.push({
      metodo,
      ruta: new URL(request.url).pathname.replace('/api/v1', ''),
      cuerpo: metodo === 'DELETE' ? null : await request.json().catch(() => null),
    });
  };
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.get(`${BASE}/api/v1/islas`, () => {
      estado.gets += 1;
      return HttpResponse.json(estado.islas);
    }),
    http.get(`${BASE}/api/v1/ramales`, ({ request }) => {
      estado.ramalesPedidos += 1;
      expect(new URL(request.url).searchParams.get('soloLibres')).toBe('true');
      return HttpResponse.json(RAMALES);
    }),
    http.post(`${BASE}/api/v1/islas`, async (contexto) => {
      await registrar('POST')(contexto);
      const nueva = isla({ id: 2, codigo: 'I-02', nombre: 'Isla 2', numero: 2, surtidores: [] });
      estado.islas = [...estado.islas, nueva];
      return HttpResponse.json(nueva, { status: 201 });
    }),
  );
  return estado;
}

/** Responde un PUT/POST/DELETE cualquiera y lo anota. */
function aceptar(estado: Estado, metodo: 'put' | 'post' | 'delete', ruta: string, respuesta: () => Response) {
  servidor.use(
    http[metodo](`${BASE}/api/v1${ruta}`, async ({ request }) => {
      estado.envios.push({
        metodo: metodo.toUpperCase(),
        ruta,
        cuerpo: metodo === 'delete' ? null : await request.json().catch(() => null),
      });
      return respuesta();
    }),
  );
}

const tarjeta = (nombre: string) => within(screen.getByRole('region', { name: nombre }));

describe('Islas', () => {
  beforeEach(() => fingirPantalla(true));
  afterEach(() => vi.unstubAllGlobals());

  it('muestra la isla con su surtidor, sus mangueras y las posiciones libres; el menu la ofrece', async () => {
    preparar();
    montar('/islas');
    expect(await screen.findByRole('heading', { level: 1, name: 'Islas y surtidores' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Islas' })).toHaveAttribute('aria-current', 'page');
    await screen.findByRole('region', { name: 'I-01 · Isla 1' });
    const isla1 = tarjeta('I-01 · Isla 1');
    expect(isla1.getAllByText('Activa')[0]).toBeInTheDocument();
    const tabla = within(screen.getByRole('table', { name: 'Mangueras del surtidor S1-I1' }));
    expect(tabla.getByRole('rowheader', { name: 'M-1-1' })).toBeInTheDocument();
    expect(tabla.getAllByText('Gasohol 90')).toHaveLength(2);
    // Posiciones 3 a 6 del primer surtidor: libres.
    expect(tabla.getByRole('rowheader', { name: 'M-3-1' }).closest('tr')).toHaveTextContent('Libre');
    expect(screen.getByRole('button', { name: 'Agregar isla 2' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Agregar surtidor S3 a la isla I-01' })).toBeInTheDocument();
  });

  it('ADMIN agrega una isla y la lista se vuelve a pedir', async () => {
    const estado = preparar();
    montar('/islas');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Agregar isla 2' }));
    expect(await screen.findByText('Isla I-02 agregada con las terminales 3 y 4.')).toBeInTheDocument();
    expect(estado.envios[0]).toEqual({ metodo: 'POST', ruta: '/islas', cuerpo: { estacionId: 1 } });
    expect(await screen.findByRole('region', { name: 'I-02 · Isla 2' })).toBeInTheDocument();
    expect(estado.gets).toBeGreaterThanOrEqual(2);
    expect(screen.getByRole('button', { name: 'Agregar isla 3' })).toBeInTheDocument();
  });

  it('desactivar un surtidor envia PUT con activo:false', async () => {
    const estado = preparar();
    aceptar(estado, 'put', '/islas/1/surtidores/10', () => HttpResponse.json(isla()));
    montar('/islas');
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Desactivar surtidor S1-I1' }));
    expect(await screen.findByText('Surtidor desactivado.')).toBeInTheDocument();
    expect(estado.envios.at(-1)).toEqual({ metodo: 'PUT', ruta: '/islas/1/surtidores/10', cuerpo: { activo: false } });
  });

  it('eliminar pide confirmacion y un 409 se muestra sin quitar la isla de la lista', async () => {
    const estado = preparar();
    aceptar(estado, 'delete', '/islas/1', () =>
      HttpResponse.json({ title: 'Conflicto', detail: 'La isla I-01 tiene movimientos y no se puede eliminar' }, { status: 409 }),
    );
    montar('/islas');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByText(/Corregir o eliminar/, { selector: 'summary' }));
    await usuario.click(await screen.findByRole('button', { name: 'Eliminar I-01' }));
    const dialogo = await screen.findByRole('dialog', { name: 'Eliminar I-01' });
    expect(within(dialogo).getByText(/Queda en el historial de cambios y no se puede deshacer/)).toBeInTheDocument();
    expect(estado.envios).toHaveLength(0);
    await usuario.click(within(dialogo).getByRole('button', { name: 'Sí, eliminar' }));
    expect(await within(dialogo).findByRole('alert')).toHaveTextContent('La isla I-01 tiene movimientos y no se puede eliminar');
    expect(screen.getByRole('region', { name: 'I-01 · Isla 1' })).toBeInTheDocument();
  });

  it('eliminar con exito avisa y vuelve a pedir la lista', async () => {
    const estado = preparar();
    aceptar(estado, 'delete', '/islas/1', () => {
      estado.islas = [];
      return new HttpResponse(null, { status: 204 });
    });
    montar('/islas');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByText(/Corregir o eliminar/, { selector: 'summary' }));
    await usuario.click(await screen.findByRole('button', { name: 'Eliminar I-01' }));
    await usuario.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Sí, eliminar' }));
    expect(await screen.findByText('Isla eliminada.')).toBeInTheDocument();
    expect(await screen.findByText('Aún no hay islas registradas.')).toBeInTheDocument();
  });

  it('un surtidor con 6 mangueras no ofrece «Agregar manguera»; uno con menos si', async () => {
    preparar();
    montar('/islas');
    await screen.findByRole('region', { name: 'I-01 · Isla 1' });
    expect(screen.getByText('El surtidor S2-I1 tiene sus 6 mangueras.')).toBeInTheDocument();
    expect(screen.getAllByRole('button', { name: 'Agregar manguera' })).toHaveLength(1);
  });

  it('agregar manguera exige elegir un ramal libre y envia {ramalId}', async () => {
    const estado = preparar();
    aceptar(estado, 'post', '/islas/1/surtidores/10/mangueras', () => HttpResponse.json(isla(), { status: 201 }));
    montar('/islas');
    const usuario = userEvent.setup();
    const boton = await screen.findByRole('button', { name: 'Agregar manguera' });
    await usuario.click(screen.getByText('Agregar manguera', { selector: 'summary' }));
    await usuario.click(boton);
    const formulario = within(boton.closest('form')!);
    expect(await formulario.findByRole('alert')).toHaveTextContent('Elige un ramal');
    expect(estado.envios).toHaveLength(0);

    const select = formulario.getByLabelText('Ramal libre');
    expect(within(select).getAllByRole('option').map((o) => o.textContent)).toEqual([
      'Elige un ramal',
      'D-R-1 · Diésel · tanque TQ-02',
      'D-R-2 · Diésel · tanque TQ-02',
    ]);
    await usuario.selectOptions(select, '81');
    await usuario.click(boton);
    expect(await screen.findByText('Manguera agregada con el ramal D-R-2.')).toBeInTheDocument();
    expect(estado.envios.at(-1)).toEqual({ metodo: 'POST', ruta: '/islas/1/surtidores/10/mangueras', cuerpo: { ramalId: 81 } });
  });

  it('reasignar una manguera envia el ramal nuevo y conserva su estado', async () => {
    const estado = preparar();
    aceptar(estado, 'put', '/islas/1/surtidores/10/mangueras/101', () => HttpResponse.json(isla()));
    montar('/islas');
    const usuario = userEvent.setup();
    const fila = (await screen.findByRole('rowheader', { name: 'M-1-1' })).closest('tr')!;
    const celda = within(fila);
    await usuario.selectOptions(celda.getByLabelText('Ramal libre'), '80');
    await usuario.click(celda.getByRole('button', { name: 'Reasignar' }));
    expect(await screen.findByText('Manguera reasignada al ramal D-R-1.')).toBeInTheDocument();
    expect(estado.envios.at(-1)).toEqual({
      metodo: 'PUT',
      ruta: '/islas/1/surtidores/10/mangueras/101',
      cuerpo: { ramalId: 80, activo: true },
    });
  });

  it('corregir una isla envia solo lo que cambio (el codigo no viaja si es el mismo) y valida el codigo', async () => {
    // Una isla sin número (creada antes de la numeración) es la única cuyo código se corrige.
    const estado = preparar('ADMIN', [isla({ numero: null })]);
    aceptar(estado, 'put', '/islas/1', () => HttpResponse.json(isla()));
    montar('/islas');
    const usuario = userEvent.setup();
    await screen.findByRole('region', { name: 'I-01 · Isla 1' });
    const tarjetaIsla = tarjeta('I-01 · Isla 1');
    const codigo = tarjetaIsla.getByLabelText('Código');
    await usuario.clear(codigo);
    await usuario.type(codigo, 'I 01');
    await usuario.click(tarjetaIsla.getByRole('button', { name: 'Guardar corrección' }));
    expect(await tarjetaIsla.findByText('Solo letras, números y guion.')).toBeInTheDocument();
    expect(estado.envios).toHaveLength(0);

    await usuario.clear(codigo);
    await usuario.type(codigo, 'I-01');
    const nombre = tarjetaIsla.getByLabelText('Nombre');
    await usuario.clear(nombre);
    await usuario.type(nombre, 'Isla norte');
    await usuario.click(tarjetaIsla.getByRole('button', { name: 'Guardar corrección' }));
    expect(await screen.findByText('Isla I-01 corregida.')).toBeInTheDocument();
    expect(estado.envios.at(-1)).toEqual({ metodo: 'PUT', ruta: '/islas/1', cuerpo: { nombre: 'Isla norte', activo: true } });
  });

  it('una isla numerada no ofrece corregir el codigo (la API lo rechaza), solo el nombre', async () => {
    const estado = preparar();
    aceptar(estado, 'put', '/islas/1', () => HttpResponse.json(isla()));
    montar('/islas');
    await screen.findByRole('region', { name: 'I-01 · Isla 1' });
    const tarjetaIsla = tarjeta('I-01 · Isla 1');
    expect(tarjetaIsla.queryByLabelText('Código')).not.toBeInTheDocument();
    const nombre = tarjetaIsla.getByLabelText('Nombre');
    await userEvent.setup().clear(nombre);
    await userEvent.setup().type(nombre, 'Isla norte');
    await userEvent.setup().click(tarjetaIsla.getByRole('button', { name: 'Guardar corrección' }));
    expect(await screen.findByText('Isla I-01 corregida.')).toBeInTheDocument();
    expect(estado.envios.at(-1)).toEqual({ metodo: 'PUT', ruta: '/islas/1', cuerpo: { nombre: 'Isla norte', activo: true } });
  });

  it('la correccion se actualiza con los datos nuevos si no se editó (otro administrador cambió el nombre)', async () => {
    const estado = preparar();
    aceptar(estado, 'put', '/islas/1', () => {
      estado.islas = [isla({ nombre: 'Isla del otro admin', activo: false })];
      return HttpResponse.json(isla({ activo: false }));
    });
    montar('/islas');
    await screen.findByRole('region', { name: 'I-01 · Isla 1' });
    expect(tarjeta('I-01 · Isla 1').getByLabelText('Nombre')).toHaveValue('Isla 1');
    await userEvent.setup().click(screen.getByRole('button', { name: 'Desactivar isla I-01' }));
    await waitFor(() => expect(tarjeta('I-01 · Isla del otro admin').getByLabelText('Nombre')).toHaveValue('Isla del otro admin'));
  });

  it('«Agregar isla» espera a que carguen las islas', async () => {
    preparar();
    servidor.use(
      http.get(`${BASE}/api/v1/islas`, async () => {
        await new Promise((resolver) => setTimeout(resolver, 150));
        return HttpResponse.json([isla()]);
      }),
    );
    montar('/islas');
    expect(await screen.findByRole('button', { name: /^Agregar isla/ })).toBeDisabled();
    await screen.findByRole('region', { name: 'I-01 · Isla 1' });
    expect(screen.getByRole('button', { name: 'Agregar isla 2' })).toBeEnabled();
  });

  it('el resumen «Eliminar el surtidor» lleva el codigo para el lector de pantalla', async () => {
    preparar();
    montar('/islas');
    const resumen = await screen.findByText(/^Eliminar el surtidor/, { selector: 'summary' });
    expect(resumen.querySelector('.g-solo-lector')).toHaveTextContent('S2-I1');
  });

  it('un 409 al desactivar se muestra tal cual y la lista se vuelve a pedir', async () => {
    const estado = preparar();
    aceptar(estado, 'put', '/islas/1', () =>
      HttpResponse.json({ title: 'Conflicto', detail: 'Otro administrador ya cambió la isla' }, { status: 409 }),
    );
    montar('/islas');
    await screen.findByRole('region', { name: 'I-01 · Isla 1' });
    const antes = estado.gets;
    await userEvent.setup().click(screen.getByRole('button', { name: 'Desactivar isla I-01' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Otro administrador ya cambió la isla');
    await waitFor(() => expect(estado.gets).toBeGreaterThan(antes));
  });

  it('el DUENO ve las islas sin botones de escritura y sin pedir ramales', async () => {
    const estado = preparar('DUENO');
    montar('/islas');
    await screen.findByRole('region', { name: 'I-01 · Isla 1' });
    expect(screen.getByText(/Solo el administrador puede hacer cambios/)).toBeInTheDocument();
    expect(within(screen.getByRole('main')).queryAllByRole('button')).toEqual([]);
    expect(screen.queryByRole('columnheader', { name: 'Acciones' })).not.toBeInTheDocument();
    expect(estado.ramalesPedidos).toBe(0);
  });
});

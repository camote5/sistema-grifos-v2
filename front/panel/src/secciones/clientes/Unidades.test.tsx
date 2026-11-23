import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import type { JsonBodyType } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, montar } from '../../pruebas/arbol';
import { preparar } from '../../pruebas/credito';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

const PRODUCTOS = [
  { id: 5, codigo: 'G90', nombre: 'Gasohol 90', tipo: 'COMBUSTIBLE', unidad: 'GAL', activo: true },
  { id: 6, codigo: 'DB5', nombre: 'Diésel B5', tipo: 'COMBUSTIBLE', unidad: 'GAL', activo: true },
];
const UNIDADES = [
  { id: 1, placa: 'ABC-123', descripcion: 'Toyota Yaris', activa: true, topePorCarga: 200.5, topePorDia: 800, productos: [5], productosNombres: ['Gasohol 90'] },
  { id: 2, placa: 'XYZ-987', activa: false, productos: [], productosNombres: [] },
];

type Envio = { metodo: string; ruta: string; cuerpo: unknown };

function escribir(metodo: 'post' | 'put', ruta: string, respuesta: () => Response) {
  const envios: Envio[] = [];
  servidor.use(
    http[metodo](`${BASE}/api/v1${ruta}`, async ({ request }) => {
      envios.push({ metodo: metodo.toUpperCase(), ruta, cuerpo: await request.json() });
      return respuesta();
    }),
  );
  return envios;
}
const ok = (cuerpo: JsonBodyType, estado = 200) => () => HttpResponse.json(cuerpo, { status: estado });

describe('Unidades autorizadas', () => {
  beforeEach(() => fingirPantalla(true));
  afterEach(() => vi.unstubAllGlobals());

  it('lista placa, descripcion, topes, combustibles y estado; sin combustibles dice «Todos»', async () => {
    preparar('ADMIN', { unidades: UNIDADES, productos: PRODUCTOS });
    montar('/clientes/1/credito');
    const tabla = await screen.findByRole('table', { name: 'Unidades autorizadas' });
    for (const columna of ['Placa', 'Descripción', 'Tope por carga', 'Tope por día', 'Combustibles', 'Estado']) {
      expect(within(tabla).getByRole('columnheader', { name: columna })).toBeInTheDocument();
    }
    const fila = within(tabla).getByRole('rowheader', { name: 'ABC-123' }).closest('tr')!;
    expect(within(fila).getByText('Toyota Yaris')).toBeInTheDocument();
    expect(within(fila).getByText('S/ 200.50')).toBeInTheDocument();
    expect(within(fila).getByText('S/ 800.00')).toBeInTheDocument();
    expect(within(fila).getByText('Gasohol 90')).toBeInTheDocument();
    expect(within(fila).getByText('Activa')).toBeInTheDocument();
    const baja = within(tabla).getByRole('rowheader', { name: 'XYZ-987' }).closest('tr')!;
    expect(within(baja).getByText('Todos')).toBeInTheDocument();
    expect(within(baja).getByText('De baja')).toBeInTheDocument();
    expect(within(baja).getAllByText('—').length).toBeGreaterThanOrEqual(2);
  });

  it('sin unidades explica que no puede cargar a credito', async () => {
    preparar('ADMIN', { productos: PRODUCTOS });
    montar('/clientes/1/credito');
    expect(await screen.findByText('Sin unidades: la empresa no puede cargar a crédito hasta registrar sus placas.')).toBeInTheDocument();
  });

  it('«Dar de baja» reenvia la unidad con los topes como TEXTO y activa=false; «Reactivar» la vuelve a activar', async () => {
    preparar('ADMIN', { unidades: UNIDADES, productos: PRODUCTOS });
    const baja = escribir('put', '/clientes/1/unidades/1', ok({ ...UNIDADES[0], activa: false }));
    const alta = escribir('put', '/clientes/1/unidades/2', ok({ ...UNIDADES[1], activa: true }));
    montar('/clientes/1/credito');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Dar de baja ABC-123' }));
    expect(await screen.findByText('Placa ABC-123 guardada.')).toBeInTheDocument();
    expect(baja).toEqual([
      {
        metodo: 'PUT',
        ruta: '/clientes/1/unidades/1',
        cuerpo: { placa: 'ABC-123', descripcion: 'Toyota Yaris', topePorCarga: '200.5', topePorDia: '800', productos: [5], activa: false },
      },
    ]);
    await usuario.click(screen.getByRole('button', { name: 'Reactivar XYZ-987' }));
    await waitFor(() => expect(alta).toHaveLength(1));
    expect(alta[0]!.cuerpo).toEqual({ placa: 'XYZ-987', productos: [], activa: true });
  });

  it('«Agregar unidad» sin combustibles marcados manda la lista vacia (= todos) y los topes como texto', async () => {
    preparar('ADMIN', { productos: PRODUCTOS });
    const envios = escribir('post', '/clientes/1/unidades', ok({ id: 9, placa: 'NEW-001', activa: true, productos: [] }, 201));
    montar('/clientes/1/credito');
    const usuario = userEvent.setup();
    await usuario.type(await screen.findByRole('textbox', { name: 'Placa' }), 'new-001');
    await usuario.type(screen.getByRole('textbox', { name: 'Descripción' }), 'Hilux');
    await usuario.type(screen.getByRole('textbox', { name: 'Tope por carga (S/, opcional)' }), '150,5');
    await usuario.type(screen.getByRole('textbox', { name: 'Tope por día (S/, opcional)' }), '800');
    await usuario.click(screen.getByRole('button', { name: 'Agregar placa' }));
    expect(await screen.findByText('Placa NEW-001 guardada.')).toBeInTheDocument();
    expect(envios).toEqual([
      {
        metodo: 'POST',
        ruta: '/clientes/1/unidades',
        cuerpo: { placa: 'new-001', descripcion: 'Hilux', topePorCarga: '150.5', topePorDia: '800', productos: [], activa: true },
      },
    ]);
    // El formulario queda limpio.
    expect(screen.getByRole('textbox', { name: 'Placa' })).toHaveValue('');
  });

  it('con combustibles marcados manda sus ids', async () => {
    preparar('ADMIN', { productos: PRODUCTOS });
    const envios = escribir('post', '/clientes/1/unidades', ok({ id: 9, placa: 'AAA-111', activa: true, productos: [5, 6] }, 201));
    montar('/clientes/1/credito');
    const usuario = userEvent.setup();
    await usuario.type(await screen.findByRole('textbox', { name: 'Placa' }), 'AAA-111');
    await usuario.click(await screen.findByRole('checkbox', { name: 'Gasohol 90' }));
    await usuario.click(screen.getByRole('checkbox', { name: 'Diésel B5' }));
    await usuario.click(screen.getByRole('button', { name: 'Agregar placa' }));
    await waitFor(() => expect(envios).toHaveLength(1));
    expect(envios[0]!.cuerpo).toEqual({ placa: 'AAA-111', productos: [5, 6], activa: true });
  });

  it('una placa duplicada: se muestra el 409 de la API junto a la placa y nada cambia en la tabla', async () => {
    preparar('ADMIN', { unidades: UNIDADES, productos: PRODUCTOS });
    escribir('post', '/clientes/1/unidades', ok({ title: 'Conflict', detail: 'La placa ABC-123 ya está registrada para esta empresa' }, 409));
    montar('/clientes/1/credito');
    const usuario = userEvent.setup();
    await usuario.type(await screen.findByRole('textbox', { name: 'Placa' }), 'ABC-123');
    await usuario.click(screen.getByRole('button', { name: 'Agregar placa' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('La placa ABC-123 ya está registrada para esta empresa');
    expect(screen.getByRole('textbox', { name: 'Placa' })).toHaveValue('ABC-123');
    expect(within(screen.getByRole('table', { name: 'Unidades autorizadas' })).getAllByRole('row')).toHaveLength(3);
  });

  it('placa vacia o tope mal escrito: se avisa y no se envia nada', async () => {
    preparar('ADMIN', { productos: PRODUCTOS });
    const envios = escribir('post', '/clientes/1/unidades', ok({}, 201));
    montar('/clientes/1/credito');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Agregar placa' }));
    expect(await screen.findByText('La placa es obligatoria.')).toBeInTheDocument();
    await usuario.type(screen.getByRole('textbox', { name: 'Placa' }), 'AAA-111');
    await usuario.type(screen.getByRole('textbox', { name: 'Tope por carga (S/, opcional)' }), '0');
    await usuario.type(screen.getByRole('textbox', { name: 'Tope por día (S/, opcional)' }), '1,500');
    await usuario.click(screen.getByRole('button', { name: 'Agregar placa' }));
    expect(await screen.findByText('El tope por carga debe ser mayor que cero')).toBeInTheDocument();
    expect(screen.getByText('Escribe el tope por día sin separador de miles, por ejemplo 1500.50')).toBeInTheDocument();
    expect(envios).toEqual([]);
  });

  it('el dueño ve las unidades sin formulario ni botones de baja', async () => {
    preparar('DUENO', { unidades: UNIDADES, productos: PRODUCTOS });
    montar('/clientes/1/credito');
    const tabla = await screen.findByRole('table', { name: 'Unidades autorizadas' });
    expect(within(tabla).queryByRole('columnheader', { name: 'Acciones' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Agregar placa' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^(Dar de baja|Reactivar)/ })).not.toBeInTheDocument();
  });
});

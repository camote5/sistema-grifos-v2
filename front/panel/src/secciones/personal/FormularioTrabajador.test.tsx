import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

const LUIS = { id: 7, dni: '40111222', nombres: 'Luis', apellidos: 'Pérez', nombreCompleto: 'Luis Pérez', telefono: '987654321', fechaIngreso: '2026-03-02', activo: true };

type Envio = { metodo: string; ruta: string; cuerpo: unknown };

function preparar(rol = 'ADMIN') {
  const envios: Envio[] = [];
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.get(`${BASE}/api/v1/trabajadores`, () => HttpResponse.json([LUIS])),
    http.get(`${BASE}/api/v1/trabajadores/7`, () => HttpResponse.json(LUIS)),
    http.get(`${BASE}/api/v1/usuarios`, () => HttpResponse.json([])),
    http.get(`${BASE}/api/v1/personal/resumen`, () => HttpResponse.json([])),
  );
  return envios;
}

function aceptar(envios: Envio[], metodo: 'put' | 'post', ruta: string, respuesta: () => Response) {
  servidor.use(
    http[metodo](`${BASE}/api/v1${ruta}`, async ({ request }) => {
      envios.push({ metodo: metodo.toUpperCase(), ruta, cuerpo: await request.json().catch(() => null) });
      return respuesta();
    }),
  );
}

describe('Formulario de trabajador', () => {
  beforeEach(() => fingirPantalla(true));
  afterEach(() => vi.unstubAllGlobals());

  it('registra un trabajador con los campos de Django, valida antes de enviar y vuelve a la lista con aviso', async () => {
    const envios = preparar();
    aceptar(envios, 'post', '/trabajadores', () => HttpResponse.json({ ...LUIS, id: 12, nombreCompleto: 'Marta Ríos' }, { status: 201 }));
    const enrutador = montar('/personal/trabajadores/nuevo');
    const usuario = userEvent.setup();
    await screen.findByRole('heading', { name: 'Nuevo trabajador' });
    await usuario.type(screen.getByLabelText('DNI'), '123');
    await usuario.type(screen.getByLabelText('Nombres'), 'Marta');
    await usuario.type(screen.getByLabelText('Apellidos'), 'Ríos');
    await usuario.type(screen.getByLabelText('Teléfono'), '12ab');
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    expect(await screen.findByText('El DNI tiene 8 dígitos.')).toBeInTheDocument();
    expect(screen.getByText('Solo números, de 6 a 15 dígitos.')).toBeInTheDocument();
    expect(envios).toEqual([]);

    await usuario.clear(screen.getByLabelText('DNI'));
    await usuario.type(screen.getByLabelText('DNI'), '45678901');
    await usuario.clear(screen.getByLabelText('Teléfono'));
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    await waitFor(() => expect(envios).toHaveLength(1));
    // Lo vacío no viaja (como `_limpio` de Django).
    expect(envios[0]).toEqual({ metodo: 'POST', ruta: '/trabajadores', cuerpo: { dni: '45678901', nombres: 'Marta', apellidos: 'Ríos' } });
    expect(await screen.findByText('Marta Ríos guardado.')).toBeInTheDocument();
    expect(enrutador.state.location.pathname).toBe('/personal');
  });

  it('los errores por campo de la API (400) se muestran en su campo y un 409 de DNI en «DNI»', async () => {
    const envios = preparar();
    aceptar(envios, 'post', '/trabajadores', () =>
      HttpResponse.json({ title: 'Datos inválidos', status: 400, detail: 'Revisa los campos marcados', errores: { fechaIngreso: 'La fecha de ingreso no puede ser futura' } }, { status: 400 }),
    );
    montar('/personal/trabajadores/nuevo');
    const usuario = userEvent.setup();
    await usuario.type(await screen.findByLabelText('DNI'), '45678901');
    await usuario.type(screen.getByLabelText('Nombres'), 'Marta');
    await usuario.type(screen.getByLabelText('Apellidos'), 'Ríos');
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    const campo = await screen.findByLabelText('Fecha de ingreso');
    await waitFor(() => expect(campo).toHaveAccessibleDescription('Sin fecha, hoy. La fecha de ingreso no puede ser futura'));
    expect(campo).toBeInvalid();

    aceptar(envios, 'post', '/trabajadores', () =>
      HttpResponse.json({ title: 'Dato duplicado', status: 409, detail: 'Ya existe un trabajador con el DNI 45678901' }, { status: 409 }),
    );
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    await waitFor(() => expect(screen.getByLabelText('DNI')).toHaveAccessibleDescription('Ya existe un trabajador con el DNI 45678901'));
  });

  it('edita sin DNI ni fecha de ingreso y manda nombres, apellidos y activo', async () => {
    const envios = preparar();
    aceptar(envios, 'put', '/trabajadores/7', () => HttpResponse.json({ ...LUIS, activo: false }));
    montar('/personal/trabajadores/7');
    const usuario = userEvent.setup();
    expect(await screen.findByRole('heading', { name: 'Editar a Luis Pérez' })).toBeInTheDocument();
    expect(screen.queryByLabelText('DNI')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Fecha de ingreso')).not.toBeInTheDocument();
    expect(screen.getByLabelText('Nombres')).toHaveValue('Luis');
    expect(screen.getByLabelText('Teléfono')).toHaveValue('987654321');
    await usuario.click(screen.getByRole('checkbox', { name: 'Activo' }));
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    await waitFor(() => expect(envios).toHaveLength(1));
    expect(envios[0]).toEqual({ metodo: 'PUT', ruta: '/trabajadores/7', cuerpo: { nombres: 'Luis', apellidos: 'Pérez', telefono: '987654321', activo: false } });
  });

  it('guardar un trabajador vuelve a pedir la programación (sus nombres salen en la cuadrícula)', async () => {
    const envios = preparar();
    let pedidosDeProgramacion = 0;
    servidor.use(
      http.get(`${BASE}/api/v1/programacion/turnos`, () => HttpResponse.json([])),
      http.get(`${BASE}/api/v1/programacion`, () => {
        pedidosDeProgramacion += 1;
        return HttpResponse.json([]);
      }),
    );
    aceptar(envios, 'put', '/trabajadores/7', () => HttpResponse.json(LUIS));
    const enrutador = montar('/programacion');
    await waitFor(() => expect(pedidosDeProgramacion).toBe(1));
    await enrutador.navigate('/personal/trabajadores/7');
    await screen.findByRole('heading', { name: 'Editar a Luis Pérez' });
    await userEvent.setup().click(screen.getByRole('button', { name: 'Guardar' }));
    await waitFor(() => expect(envios).toHaveLength(1));
    await screen.findByText('Luis Pérez guardado.');
    // Se vuelve a la cuadrícula dentro del tiempo de frescura: aun así se pide de nuevo.
    await enrutador.navigate('/programacion');
    await waitFor(() => expect(pedidosDeProgramacion).toBe(2));
  });

  it('un trabajador que no existe dice que no se encontró', async () => {
    preparar();
    servidor.use(http.get(`${BASE}/api/v1/trabajadores/99`, () => HttpResponse.json({ title: 'No encontrado', detail: 'No existe' }, { status: 404 })));
    montar('/personal/trabajadores/99');
    expect(await screen.findByText('No encontramos a ese trabajador')).toBeInTheDocument();
  });

  it('el DUENO no ve el formulario ni lo pide', async () => {
    preparar('DUENO');
    montar('/personal/trabajadores/nuevo');
    expect(await screen.findByText('Solo el administrador puede registrar o editar trabajadores.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Guardar' })).not.toBeInTheDocument();
  });

  it('al registrar con volver interno lleva a crear la cuenta del trabajador nuevo, con el mismo volver', async () => {
    const envios = preparar();
    aceptar(envios, 'post', '/trabajadores', () => HttpResponse.json({ ...LUIS, id: 12, nombreCompleto: 'Marta Ríos' }, { status: 201 }));
    const enrutador = montar('/personal/trabajadores/nuevo?volver=/programacion?semana=2026-11-23');
    const usuario = userEvent.setup();
    await usuario.type(await screen.findByLabelText('DNI'), '45678901');
    await usuario.type(screen.getByLabelText('Nombres'), 'Marta');
    await usuario.type(screen.getByLabelText('Apellidos'), 'Ríos');
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/personal/cuentas/nueva'));
    const parametros = new URLSearchParams(enrutador.state.location.search);
    expect(parametros.get('trabajador')).toBe('12');
    expect(parametros.get('volver')).toBe('/programacion?semana=2026-11-23');
  });

  it('con volver externo guarda y vuelve a Personal', async () => {
    const envios = preparar();
    aceptar(envios, 'post', '/trabajadores', () => HttpResponse.json({ ...LUIS, id: 12, nombreCompleto: 'Marta Ríos' }, { status: 201 }));
    const enrutador = montar(`/personal/trabajadores/nuevo?volver=${encodeURIComponent('//otro')}`);
    const usuario = userEvent.setup();
    await usuario.type(await screen.findByLabelText('DNI'), '45678901');
    await usuario.type(screen.getByLabelText('Nombres'), 'Marta');
    await usuario.type(screen.getByLabelText('Apellidos'), 'Ríos');
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/personal'));
  });

  it('«Cancelar» con volver interno lleva ahí', async () => {
    preparar();
    montar('/personal/trabajadores/nuevo?volver=/programacion');
    expect(await screen.findByRole('link', { name: 'Cancelar' })).toHaveAttribute('href', '/programacion');
  });
});

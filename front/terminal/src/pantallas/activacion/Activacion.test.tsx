import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';
import { BASE, equipoSinActivar, montar, sinSesion } from '../../pruebas/arbol';
import { servidor } from '../../pruebas/preparar';

const EQUIPO = {
  terminalId: 3,
  codigo: 'T-03',
  nombre: 'Tablet isla 3',
  islaCodigo: 'I-03',
  estacionCodigo: 'E01',
  estacionNombre: 'Principal',
  mangueras: [1, 2],
  turno: null,
};

function solicitudCreada(cuerpos: unknown[] = []) {
  servidor.use(
    http.post(`${BASE}/api/v1/activacion/solicitudes`, async ({ request }) => {
      cuerpos.push(await request.json());
      return HttpResponse.json({ solicitudId: 12, secreto: null, venceEn: '2026-11-24T14:35:00-05:00' });
    }),
  );
  return cuerpos;
}

describe('Activacion', () => {
  it('un equipo activado (equipo 200) pasa al ingreso', async () => {
    servidor.use(http.post(`${BASE}/api/v1/auth/terminal/equipo`, () => HttpResponse.json(EQUIPO)));
    sinSesion();
    const { enrutador } = montar('/activar');
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/'));
  });

  it('un equipo sin activar (400) o desvinculado (403) queda en /activar', async () => {
    equipoSinActivar();
    sinSesion();
    const { enrutador } = montar('/activar');
    expect(await screen.findByRole('heading', { level: 1, name: 'Activar este equipo' })).toBeInTheDocument();
    expect(enrutador.state.location.pathname).toBe('/activar');
    expect(screen.getByLabelText('Referencia del equipo')).toBeInTheDocument();
  });

  it('una referencia vacía muestra el mensaje y no envía nada', async () => {
    equipoSinActivar();
    sinSesion();
    const cuerpos = solicitudCreada();
    montar('/activar');
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Pedir activación' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Escribe una referencia del equipo');
    expect(cuerpos).toHaveLength(0);
  });

  it('pide la activación con la referencia, muestra el número y la hora y deja la solicitud en la URL', async () => {
    equipoSinActivar();
    sinSesion();
    const cuerpos = solicitudCreada();
    const { enrutador } = montar('/activar');
    const usuaria = userEvent.setup();
    const campo = await screen.findByLabelText('Referencia del equipo');
    expect(campo).toHaveAttribute('maxlength', '50');
    await usuaria.type(campo, 'Tablet isla 3');
    await usuaria.click(screen.getByRole('button', { name: 'Pedir activación' }));

    expect(await screen.findByText('Solicitud N.º 12')).toBeInTheDocument();
    expect(screen.getByText(/vence a las 14:35/)).toBeInTheDocument();
    expect(screen.getByText(/Pide al administrador que la apruebe en Solicitudes de ingreso y te dé el código/)).toBeInTheDocument();
    expect(cuerpos).toEqual([{ referencia: 'Tablet isla 3' }]);
    expect(enrutador.state.location.search).toContain('solicitud=12');
  });

  it('recargar con ?solicitud= muestra el paso del código; «Pedir otra activación» vuelve al primero', async () => {
    equipoSinActivar();
    sinSesion();
    montar('/activar?solicitud=12');
    const usuaria = userEvent.setup();
    expect(await screen.findByText('Solicitud N.º 12')).toBeInTheDocument();
    expect(screen.getByLabelText('Código de activación')).toBeInTheDocument();
    await usuaria.click(screen.getByRole('button', { name: 'Pedir otra activación' }));
    expect(await screen.findByLabelText('Referencia del equipo')).toBeInTheDocument();
    expect(screen.queryByText('Solicitud N.º 12')).not.toBeInTheDocument();
  });

  it('un código incorrecto o vencido muestra el mensaje de la API y deja reintentar; el correcto lleva al ingreso', async () => {
    equipoSinActivar();
    sinSesion();
    const canjes: unknown[] = [];
    let intentos = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/activacion/canje`, async ({ request }) => {
        canjes.push(await request.json());
        intentos += 1;
        if (intentos === 1) {
          return HttpResponse.json({ title: 'Acceso denegado', status: 403, detail: 'El código no es correcto o ya venció' }, { status: 403 });
        }
        // Tras el canje el equipo ya tiene credencial: la siguiente consulta del equipo responde 200.
        servidor.use(http.post(`${BASE}/api/v1/auth/terminal/equipo`, () => HttpResponse.json(EQUIPO)));
        return HttpResponse.json({ credencial: null });
      }),
    );
    const { enrutador } = montar('/activar?solicitud=12');
    const usuaria = userEvent.setup();
    const campo = await screen.findByLabelText('Código de activación');
    await usuaria.type(campo, 'ABCD1234');
    await usuaria.click(screen.getByRole('button', { name: 'Activar' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('El código no es correcto o ya venció');
    expect(screen.getByLabelText('Código de activación')).toHaveValue('ABCD1234');

    await usuaria.click(screen.getByRole('button', { name: 'Activar' }));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/'));
    expect(canjes).toEqual([
      { solicitudId: 12, codigo: 'ABCD1234' },
      { solicitudId: 12, codigo: 'ABCD1234' },
    ]);
  });

  it('M1: «Pedir otra activación» no arrastra el error del código anterior', async () => {
    equipoSinActivar();
    sinSesion();
    servidor.use(
      http.post(`${BASE}/api/v1/activacion/canje`, () =>
        HttpResponse.json({ title: 'Acceso denegado', status: 403, detail: 'El código no es correcto o ya venció' }, { status: 403 }),
      ),
    );
    montar('/activar?solicitud=12');
    const usuaria = userEvent.setup();
    await usuaria.type(await screen.findByLabelText('Código de activación'), 'MALO');
    await usuaria.click(screen.getByRole('button', { name: 'Activar' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('El código no es correcto');
    await usuaria.click(screen.getByRole('button', { name: 'Pedir otra activación' }));
    expect(await screen.findByLabelText('Referencia del equipo')).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('un código vacío no se envía', async () => {
    equipoSinActivar();
    sinSesion();
    montar('/activar?solicitud=12');
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Activar' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Escribe el código de activación');
  });
});

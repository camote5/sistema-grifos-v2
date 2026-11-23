import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

type Estado = { cambios: unknown[]; salidas: number };

/** Sesión de administrador; el cambio de contraseña responde lo que pase cada prueba. */
function preparar(cambio: () => Response = () => new HttpResponse(null, { status: 204 })): Estado {
  const estado: Estado = { cambios: [], salidas: 0 };
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken()),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.post(`${BASE}/api/v1/auth/clave`, async ({ request }) => {
      estado.cambios.push(await request.json());
      return cambio();
    }),
    http.post(`${BASE}/api/v1/auth/salir`, () => {
      estado.salidas += 1;
      return new HttpResponse(null, { status: 204 });
    }),
  );
  return estado;
}

const actual = () => screen.getByLabelText('Contraseña actual');
const nueva = () => screen.getByLabelText('Contraseña nueva');
const repetida = () => screen.getByLabelText('Repite la contraseña nueva');

async function escribir(a: string, n: string, r: string) {
  const usuario = userEvent.setup();
  await usuario.type(actual(), a);
  await usuario.type(nueva(), n);
  await usuario.type(repetida(), r);
  await usuario.click(screen.getByRole('button', { name: 'Cambiar contraseña' }));
}

describe('CambiarClave', () => {
  beforeEach(() => fingirPantalla(true));
  afterEach(() => vi.unstubAllGlobals());

  it('el menu tiene «Cambiar contraseña» al pie, junto a «Salir»', async () => {
    preparar();
    montar('/cuenta/clave');
    const menu = await screen.findByRole('navigation', { name: 'Principal' });
    expect(within(menu).getByRole('link', { name: 'Cambiar contraseña' })).toHaveAttribute('href', '/cuenta/clave');
    expect(within(menu).getByRole('button', { name: 'Salir' })).toBeInTheDocument();
  });

  it('los campos tienen los autocomplete, minlength y maxlength que piden los gestores de contraseñas', async () => {
    preparar();
    montar('/cuenta/clave');
    await screen.findByRole('heading', { level: 1, name: 'Cambiar contraseña' });
    expect(actual()).toHaveAttribute('autocomplete', 'current-password');
    for (const campo of [nueva(), repetida()]) {
      expect(campo).toHaveAttribute('autocomplete', 'new-password');
      expect(campo).toHaveAttribute('minlength', '8');
      expect(campo).toHaveAttribute('maxlength', '72');
      expect(campo).toHaveAttribute('type', 'password');
    }
  });

  it('si las nuevas no coinciden avisa, deja el foco en la repetida y no envia', async () => {
    const api = preparar();
    montar('/cuenta/clave');
    await screen.findByRole('heading', { level: 1, name: 'Cambiar contraseña' });
    await escribir('actual-123', 'nueva-12345', 'nueva-54321');
    expect(await screen.findByText('Las contraseñas nuevas no coinciden')).toBeInTheDocument();
    expect(repetida()).toHaveFocus();
    expect(api.cambios).toHaveLength(0);
  });

  it('una nueva de 7 caracteres avisa antes de enviar', async () => {
    const api = preparar();
    montar('/cuenta/clave');
    await screen.findByRole('heading', { level: 1, name: 'Cambiar contraseña' });
    await escribir('actual-123', '1234567', '1234567');
    expect(await screen.findByText('La contraseña nueva debe tener de 8 a 72 caracteres')).toBeInTheDocument();
    expect(nueva()).toHaveFocus();
    expect(api.cambios).toHaveLength(0);
  });

  it('sin la contraseña actual avisa y no envia', async () => {
    const api = preparar();
    montar('/cuenta/clave');
    await screen.findByRole('heading', { level: 1, name: 'Cambiar contraseña' });
    const usuario = userEvent.setup();
    await usuario.type(nueva(), 'nueva-12345');
    await usuario.type(repetida(), 'nueva-12345');
    await usuario.click(screen.getByRole('button', { name: 'Cambiar contraseña' }));
    expect(await screen.findByText('Escribe tu contraseña actual')).toBeInTheDocument();
    expect(actual()).toHaveFocus();
    expect(api.cambios).toHaveLength(0);
  });

  it.each([401, 422])('un %i de la API muestra su detalle con foco en «Contraseña actual»', async (estado) => {
    preparar(() => HttpResponse.json({ title: 'Error', detail: 'La contraseña actual no es correcta' }, { status: estado }));
    montar('/cuenta/clave');
    await screen.findByRole('heading', { level: 1, name: 'Cambiar contraseña' });
    await escribir('equivocada', 'nueva-12345', 'nueva-12345');
    expect(await screen.findByRole('alert')).toHaveTextContent('La contraseña actual no es correcta');
    await waitFor(() => expect(actual()).toHaveFocus());
    // Sigue en el panel: la sesión no se tocó.
    expect(screen.getByRole('heading', { level: 1, name: 'Cambiar contraseña' })).toBeInTheDocument();
  });

  it('un 422 sobre la contraseña nueva se muestra bajo «Contraseña nueva» y lleva el foco ahi', async () => {
    preparar(() => HttpResponse.json({ title: 'Error', detail: 'La contraseña nueva debe ser distinta de la actual' }, { status: 422 }));
    montar('/cuenta/clave');
    await screen.findByRole('heading', { level: 1, name: 'Cambiar contraseña' });
    await escribir('misma-12345', 'otra-123456', 'otra-123456');
    expect(await screen.findByText('La contraseña nueva debe ser distinta de la actual')).toBeInTheDocument();
    await waitFor(() => expect(nueva()).toHaveFocus());
    expect(nueva()).toHaveAccessibleDescription(/La contraseña nueva debe ser distinta de la actual/);
    expect(actual()).not.toHaveAttribute('aria-invalid', 'true');
  });

  it('una contraseña nueva de solo espacios se rechaza antes de enviar', async () => {
    const api = preparar();
    montar('/cuenta/clave');
    await screen.findByRole('heading', { level: 1, name: 'Cambiar contraseña' });
    await escribir('actual-123', '        ', '        ');
    expect(await screen.findByText('La contraseña nueva no puede ser solo espacios')).toBeInTheDocument();
    expect(nueva()).toHaveFocus();
    expect(api.cambios).toHaveLength(0);
  });

  it('con exito envia actual y nueva, cierra la sesion y vuelve al ingreso con el aviso', async () => {
    const api = preparar();
    const enrutador = montar('/cuenta/clave');
    await screen.findByRole('heading', { level: 1, name: 'Cambiar contraseña' });
    await escribir('actual-123', 'nueva-12345', 'nueva-12345');

    expect(await screen.findByRole('heading', { name: 'Ingresar al panel' })).toBeInTheDocument();
    expect(api.cambios).toEqual([{ actual: 'actual-123', nueva: 'nueva-12345' }]);
    expect(api.salidas).toBe(1);
    expect(enrutador.state.location.pathname).toBe('/ingreso');
    expect(screen.getByRole('status')).toHaveTextContent('Tu contraseña cambió. Ingresa con la nueva.');
  });
});

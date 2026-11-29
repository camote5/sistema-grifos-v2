import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { fingirPantalla } from '../pruebas/pantalla';
import { useTotalDeSolicitudes } from '../consultas/useSolicitudes';
import { iniciales, MenuPrincipal } from './MenuPrincipal';

function montar(ruta: string, alSalir = vi.fn(), rol = 'ADMIN') {
  const enrutador = createMemoryRouter(
    [{ path: '*', element: <MenuPrincipal usuario={{ nombre: 'Rosa Díaz', username: 'rosa', rol }} alSalir={alSalir} /> }],
    { initialEntries: [ruta] },
  );
  render(<RouterProvider router={enrutador} />);
  return alSalir;
}

// El contador real se prueba con la aplicación completa en ContadorDeSolicitudes.test.tsx.
vi.mock('../consultas/useSolicitudes', () => ({ useTotalDeSolicitudes: vi.fn(() => undefined) }));
// El contador de avisos del asistente se prueba con la aplicación completa en Asistente.test.tsx.
vi.mock('../consultas/useAvisosDelAsistente', () => ({ useAvisosDelAsistente: vi.fn(() => ({ data: undefined })) }));

describe('MenuPrincipal', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.mocked(useTotalDeSolicitudes).mockReturnValue(undefined);
  });

  it('el grupo «Equipos» ofrece Terminales y Solicitudes de ingreso al administrador, con el contador ámbar', () => {
    fingirPantalla(true);
    vi.mocked(useTotalDeSolicitudes).mockReturnValue(3);
    montar('/');
    const grupo = within(screen.getByRole('navigation', { name: 'Principal' })).getByRole('list', { name: 'Equipos' });
    expect(within(grupo).getAllByRole('link').map((a) => a.textContent)).toEqual(['Terminales', 'Solicitudes de ingreso · 3 pendientes', 'Estaciones', 'Historial de cambios']);
    expect(within(grupo).getByRole('link', { name: /^Solicitudes de ingreso.*3.*pendientes$/ })).toHaveAttribute('href', '/solicitudes');
  });

  it('sin pendientes no hay contador', () => {
    fingirPantalla(true);
    vi.mocked(useTotalDeSolicitudes).mockReturnValue(0);
    montar('/');
    expect(screen.getByRole('link', { name: 'Solicitudes de ingreso' })).toBeInTheDocument();
  });

  it('el dueño no ve Solicitudes de ingreso ni su contador, y no se consulta', () => {
    fingirPantalla(true);
    vi.mocked(useTotalDeSolicitudes).mockClear();
    vi.mocked(useTotalDeSolicitudes).mockReturnValue(3);
    montar('/', vi.fn(), 'DUENO');
    const grupo = within(screen.getByRole('navigation', { name: 'Principal' })).getByRole('list', { name: 'Equipos' });
    expect(within(grupo).getAllByRole('link').map((a) => a.textContent)).toEqual(['Terminales', 'Estaciones', 'Historial de cambios']);
    expect(useTotalDeSolicitudes).not.toHaveBeenCalled();
  });

  it('es un solo nav con Resumen, Comprobantes, el usuario y Salir', () => {
    fingirPantalla(true);
    montar('/');
    expect(screen.getAllByRole('navigation')).toHaveLength(1);
    expect(screen.getByRole('link', { name: 'Resumen' })).toHaveAttribute('href', '/');
    expect(screen.getByRole('link', { name: 'Comprobantes' })).toHaveAttribute('href', '/comprobantes');
    expect(screen.getByText('Rosa Díaz')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Salir' })).toBeInTheDocument();
  });

  it('agrupa las secciones bajo «Operación» y marca Resumen como la actual', () => {
    fingirPantalla(true);
    montar('/');
    const nav = screen.getByRole('navigation', { name: 'Principal' });
    const grupo = within(nav).getByRole('list', { name: 'Operación' });
    expect(within(grupo).getAllByRole('link').map((a) => a.textContent)).toEqual(['Resumen', 'Comprobantes', 'Turnos y cajas', 'Islas', 'Tanques', 'Combustibles']);
    expect(within(grupo).getByRole('link', { name: 'Resumen' })).toHaveAttribute('aria-current', 'page');
  });

  it('«Cambiar contraseña» es un enlace de navegación y se marca como actual en su página', () => {
    fingirPantalla(true);
    montar('/cuenta/clave');
    expect(screen.getByRole('link', { name: 'Cambiar contraseña' })).toHaveAttribute('aria-current', 'page');
    expect(screen.getByRole('link', { name: 'Resumen' })).not.toHaveAttribute('aria-current');
  });

  it('al pie muestra iniciales, nombre y el rol en texto', () => {
    fingirPantalla(true);
    montar('/');
    const nav = screen.getByRole('navigation', { name: 'Principal' });
    expect(nav).toHaveTextContent('Rosa Díaz · Administrador');
    expect(within(nav).getByText('RD')).toHaveAttribute('aria-hidden', 'true');
  });

  it('el rol DUENO se muestra como «Dueño»', () => {
    fingirPantalla(true);
    montar('/', vi.fn(), 'DUENO');
    expect(screen.getByRole('navigation', { name: 'Principal' })).toHaveTextContent('Rosa Díaz · Dueño');
  });

  it('muestra la marca GRIFO y «Panel»', () => {
    fingirPantalla(true);
    montar('/');
    const nav = screen.getByRole('navigation', { name: 'Principal' });
    expect(within(nav).getByText('GRIFO')).toBeInTheDocument();
    expect(within(nav).getByText('Panel')).toBeInTheDocument();
  });

  it('marca solo la sección actual con aria-current="page"', () => {
    fingirPantalla(true);
    montar('/comprobantes');
    expect(screen.getByRole('link', { name: 'Comprobantes' })).toHaveAttribute('aria-current', 'page');
    expect(screen.getByRole('link', { name: 'Resumen' })).not.toHaveAttribute('aria-current');
  });

  it('en pantalla angosta el menú es un popover gobernado por el botón Menú', () => {
    fingirPantalla(false);
    montar('/');
    const boton = screen.getByRole('button', { name: 'Menú' });
    const lista = document.getElementById(boton.getAttribute('aria-controls') ?? '');
    expect(lista).toHaveAttribute('popover', 'auto');
    expect(boton).toHaveAttribute('popovertarget', lista?.id);
  });

  it('en pantalla ancha no hay botón Menú ni popover', () => {
    fingirPantalla(true);
    montar('/');
    expect(screen.queryByRole('button', { name: 'Menú' })).not.toBeInTheDocument();
    expect(document.getElementById('menu-principal')).not.toHaveAttribute('popover');
  });

  it('Salir avisa a quien lo usa', async () => {
    fingirPantalla(true);
    const alSalir = montar('/');
    await userEvent.setup().click(screen.getByRole('button', { name: 'Salir' }));
    expect(alSalir).toHaveBeenCalledOnce();
  });

  it('las iniciales salen del nombre y, sin nombre, del usuario', () => {
    expect(iniciales('Rosa Díaz', 'rosa')).toBe('RD');
    expect(iniciales('  ana maria quispe ', 'ana')).toBe('AM');
    expect(iniciales(undefined, 'rosa')).toBe('R');
    expect(iniciales('', 'jperez')).toBe('J');
  });
});

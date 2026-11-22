import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { fingirPantalla } from '../pruebas/pantalla';
import { MenuPrincipal } from './MenuPrincipal';

function montar(ruta: string, alSalir = vi.fn()) {
  const enrutador = createMemoryRouter(
    [{ path: '*', element: <MenuPrincipal usuario={{ nombre: 'Ana Quispe', rol: 'ADMIN' }} alSalir={alSalir} /> }],
    { initialEntries: [ruta] },
  );
  render(<RouterProvider router={enrutador} />);
  return alSalir;
}

describe('MenuPrincipal', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('es un solo nav con Resumen, Comprobantes, el usuario y Salir', () => {
    fingirPantalla(true);
    montar('/');
    expect(screen.getAllByRole('navigation')).toHaveLength(1);
    expect(screen.getByRole('link', { name: 'Resumen' })).toHaveAttribute('href', '/');
    expect(screen.getByRole('link', { name: 'Comprobantes' })).toHaveAttribute('href', '/comprobantes');
    expect(screen.getByText('Ana Quispe')).toBeInTheDocument();
    expect(screen.getByText('ADMIN')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Salir' })).toBeInTheDocument();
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
});

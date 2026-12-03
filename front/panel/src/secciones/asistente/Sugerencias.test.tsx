import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { Sugerencias } from './Sugerencias';

function botones() {
  return screen.getAllByRole('button').map((b) => b.textContent);
}

describe('Sugerencias · guía de la pantalla', () => {
  it('en una pantalla con guía, el administrador la tiene primero y a un toque', () => {
    const elegidas: string[] = [];
    render(<Sugerencias rol="ADMIN" ruta="/cajas/12" deshabilitadas={false} alElegir={(p) => elegidas.push(p)} />);
    expect(botones()[0]).toBe('Guía de esta pantalla');
    screen.getByRole('button', { name: 'Guía de esta pantalla' }).click();
    expect(elegidas).toEqual(['¿Cómo cierro una caja?']);
  });

  it('en combustibles y en estaciones no se ofrece guía: cambiar un precio y bloquear son del dueño', () => {
    for (const ruta of ['/combustibles', '/estaciones', '/estaciones/1']) {
      const { unmount } = render(<Sugerencias rol="ADMIN" ruta={ruta} deshabilitadas={false} alElegir={() => {}} />);
      expect(botones()).not.toContain('Guía de esta pantalla');
      unmount();
    }
  });

  it('en una pantalla sin guía, o para el dueño, no aparece', () => {
    const { unmount } = render(<Sugerencias rol="ADMIN" ruta="/asistente" deshabilitadas={false} alElegir={() => {}} />);
    expect(botones()).not.toContain('Guía de esta pantalla');
    expect(botones()).toContain('Guías de uso');
    unmount();
    render(<Sugerencias rol="DUENO" ruta="/cajas" deshabilitadas={false} alElegir={() => {}} />);
    expect(botones()).toEqual(['Ventas de ayer', 'Stock de tanques', 'Merma del mes']);
  });
});

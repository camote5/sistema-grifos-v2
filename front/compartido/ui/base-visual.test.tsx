import { readFileSync } from 'node:fs';
import { render, screen } from '@testing-library/react';
import { Pastilla } from './Pastilla';


describe('base visual', () => {
  it('Pastilla tiene el tono azul', () => {
    render(<Pastilla tono="azul">Informativo</Pastilla>);
    expect(screen.getByText('Informativo')).toHaveClass('g-pastilla', 'g-pastilla--azul');
  });

  it('estilos.css solo usa la fuente de Inter (variable) y la define con Inter', () => {
    // Vitest corre desde front/compartido.
    const css = readFileSync('ui/estilos.css', 'utf8');
    const usos = [...css.matchAll(/font-family\s*:\s*([^;]+);/g)].map((m) => m[1]?.trim());
    const definicion = /--g-fuente\s*:\s*([^;]+);/.exec(css)?.[1];
    expect(definicion).toMatch(/Inter/);
    expect(usos.length).toBeGreaterThan(0);
    // La propia definición de la variable no es un `font-family:`; todo uso es la variable.
    expect(usos.every((uso) => uso === 'var(--g-fuente)')).toBe(true);
  });

  describe('contraste mínimo de los controles (WCAG 1.4.11, 3:1)', () => {
    const luz = (hex: string) => {
      const [r = 0, g = 0, b = 0] = [1, 3, 5].map((i) => {
        const c = parseInt(hex.slice(i, i + 2), 16) / 255;
        return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
      });
      return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    };
    const contraste = (a: string, b: string) => {
      const [claro = 0, oscuro = 0] = [luz(a), luz(b)].sort((x, y) => y - x);
      return (claro + 0.05) / (oscuro + 0.05);
    };
    const css = readFileSync('ui/estilos.css', 'utf8');
    const [claro = '', oscuro = ''] = css.split('@media (prefers-color-scheme: dark)');
    const token = (bloque: string, nombre: string) => new RegExp(`--g-${nombre}\\s*:\\s*(#[0-9a-fA-F]{6})`).exec(bloque)?.[1] ?? '';

    it('el borde de los controles es #64748b y llega a 3:1 sobre blanco', () => {
      expect(token(claro, 'borde')).toBe('#64748b');
      expect(contraste(token(claro, 'borde'), token(claro, 'tarjeta'))).toBeGreaterThanOrEqual(3);
    });

    it('en modo oscuro el borde llega a 3:1 sobre la tarjeta y la superficie', () => {
      expect(contraste(token(oscuro, 'borde'), token(oscuro, 'tarjeta'))).toBeGreaterThanOrEqual(3);
      expect(contraste(token(oscuro, 'borde'), token(oscuro, 'superficie'))).toBeGreaterThanOrEqual(3);
    });

    it('los botones de acción de Comprobantes (contorno gris y rojo) llegan a 3:1 sobre blanco', () => {
      const acciones = readFileSync('../panel/src/secciones/comprobantes/comprobantes.css', 'utf8');
      expect(acciones).not.toMatch(/#cbd5e1|#fca5a5/i);
      const rojo = /\.g-boton--peligro \{[^}]*border-color:\s*(#[0-9a-fA-F]{6})/.exec(acciones)?.[1] ?? '';
      expect(contraste(rojo, '#ffffff')).toBeGreaterThanOrEqual(3);
    });
  });

  describe('menú lateral oscuro', () => {
    const luz = (hex: string) => {
      const [r = 0, g = 0, b = 0] = [1, 3, 5].map((i) => {
        const c = parseInt(hex.slice(i, i + 2), 16) / 255;
        return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
      });
      return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    };
    const contraste = (a: string, b: string) => {
      const [claro = 0, oscuro = 0] = [luz(a), luz(b)].sort((x, y) => y - x);
      return (claro + 0.05) / (oscuro + 0.05);
    };
    const estilos = readFileSync('ui/estilos.css', 'utf8');
    const panel = readFileSync('../panel/src/panel.css', 'utf8');
    const token = (nombre: string) => new RegExp(`--g-${nombre}\\s*:\\s*(#[0-9a-fA-F]{6})`).exec(estilos)?.[1] ?? '';

    it('el anillo de foco del menú usa --g-menu-marca y llega a 3:1 sobre el fondo y sobre el ítem actual', () => {
      expect(panel).toMatch(/\.panel-menu :focus-visible \{[^}]*outline-color:\s*var\(--g-menu-marca\)/);
      expect(contraste(token('menu-marca'), token('menu'))).toBeGreaterThanOrEqual(3);
      expect(contraste(token('menu-marca'), token('menu-actual'))).toBeGreaterThanOrEqual(3);
    });

    it('la raya del ítem actual y el avatar usan tokens, no colores fijos', () => {
      expect(panel).not.toMatch(/#93c5fd|#1e40af/i);
      expect(panel).toMatch(/inset 4px 0 0 var\(--g-menu-marca\)/);
      expect(panel).toMatch(/background:\s*var\(--g-menu-avatar\)/);
    });
  });
});

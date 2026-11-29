import { render } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { PetroIA } from './PetroIA';

const GOTA = 'M110 14 C110 14 40 104 40 158 a70 70 0 0 0 140 0 C180 104 110 14 110 14 Z';

function dibujar(gesto: 'tranquilo' | 'alerta' | 'contento' | 'pensando', tamano = 64) {
  const { container } = render(<PetroIA gesto={gesto} tamano={tamano} />);
  return container.querySelector('svg')!;
}

const rellenos = (svg: SVGSVGElement) => [...svg.querySelectorAll('[fill]')].map((e) => e.getAttribute('fill'));
const trazos = (svg: SVGSVGElement) => [...svg.querySelectorAll('[stroke]')].map((e) => e.getAttribute('stroke'));

describe('PetroIA', () => {
  it.each(['tranquilo', 'alerta', 'contento', 'pensando'] as const)('dibuja el gesto %s con su clase', (gesto) => {
    const svg = dibujar(gesto);
    expect(svg).toHaveClass('petroia', `petroia--${gesto}`);
    for (const otro of ['tranquilo', 'alerta', 'contento', 'pensando'].filter((g) => g !== gesto)) {
      expect(svg).not.toHaveClass(`petroia--${otro}`);
    }
    // Lo que distingue a cada gesto (apéndice A): la señal ámbar, los puntos azules, los ojos cerrados que sonríen.
    expect(svg.querySelector('.petroia__senal') !== null).toBe(gesto === 'alerta');
    expect(svg.querySelectorAll('.petroia__punto')).toHaveLength(gesto === 'pensando' ? 3 : 0);
    expect(svg.querySelector('.petroia__ojos--cerrados') !== null).toBe(gesto === 'contento');
    expect(svg.querySelector('.petroia__brazo--saludo') !== null).toBe(gesto === 'tranquilo');
  });

  it('usa el trazo de la gota y los colores del apéndice A', () => {
    const svg = dibujar('tranquilo', 80);
    expect(svg).toHaveAttribute('viewBox', '0 0 220 250');
    expect(svg).toHaveAttribute('height', '80');
    expect(svg).toHaveAttribute('width', String((80 * 220) / 250));
    // Es un dibujo: quien lo use le pone nombre (la burbuja es un botón con el suyo).
    expect(svg).toHaveAttribute('aria-hidden', 'true');
    const cuerpo = svg.querySelector('.petroia__cuerpo')!;
    expect(cuerpo).toHaveAttribute('d', GOTA);
    expect(cuerpo).toHaveAttribute('fill', '#1e2a3a');
    expect(trazos(svg)).toContain('#5f7fb0');
    expect(rellenos(svg)).toEqual(expect.arrayContaining(['#ffffff', '#0b1220', '#fb7185']));

    expect(rellenos(dibujar('alerta'))).toContain('#f59e0b');
    expect(rellenos(dibujar('pensando'))).toContain('#1d4ed8');
  });
});

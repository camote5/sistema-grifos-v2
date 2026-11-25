import { act, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { JORNADA } from '../pruebas/arbol';
import { BarraDeJornada, formatoDeTrabajado } from './BarraDeJornada';

function mostrar(cambios: Partial<typeof JORNADA> = {}) {
  return render(<BarraDeJornada jornada={{ ...JORNADA, ...cambios }} />);
}

describe('BarraDeJornada', () => {
  afterEach(() => vi.useRealTimers());

  it('el contador parte de los segundos trabajados y avanza con el reloj monotónico', () => {
    vi.useFakeTimers();
    mostrar();
    expect(screen.getByText('Jornada')).toBeInTheDocument();
    expect(screen.getByText('03:42:10')).toBeInTheDocument();
    act(() => {
      vi.advanceTimersByTime(5000);
    });
    expect(screen.getByText('03:42:15')).toBeInTheDocument();
  });

  it('no depende del reloj del equipo: si Date salta, el contador sigue el monotónico', () => {
    vi.useFakeTimers();
    mostrar();
    act(() => {
      vi.setSystemTime(new Date('2030-01-01T00:00:00Z'));
      vi.advanceTimersByTime(2000);
    });
    expect(screen.getByText('03:42:12')).toBeInTheDocument();
  });

  it('antes del fin dice «turno hasta las HH:mm»', () => {
    mostrar();
    expect(screen.getByText('turno hasta las 14:00')).toBeInTheDocument();
  });

  it('pasado el fin del turno dice «extra desde las HH:mm»', () => {
    mostrar({ ahora: '2026-11-24T14:30:00-05:00' });
    expect(screen.getByText('extra desde las 14:00')).toBeInTheDocument();
    expect(screen.queryByText(/turno hasta/)).not.toBeInTheDocument();
  });

  it('una jornada no programada (la API manda null en el turno) dice «sin turno programado»', () => {
    render(<BarraDeJornada jornada={{ ...JORNADA, programada: false, programadoInicio: null, programadoFin: null } as never} />);
    expect(screen.getByText('sin turno programado')).toBeInTheDocument();
  });

  it('muestra la tardanza solo si la hay', () => {
    const { unmount } = mostrar();
    expect(screen.queryByText(/Tardanza/)).not.toBeInTheDocument();
    unmount();
    mostrar({ minutosTardanza: 20 });
    expect(screen.getByText('Tardanza: 20 min')).toBeInTheDocument();
  });

  it('formatoDeTrabajado: «H h M min»', () => {
    expect(formatoDeTrabajado(222)).toBe('3 h 42 min');
    expect(formatoDeTrabajado(480)).toBe('8 h 0 min');
  });
});

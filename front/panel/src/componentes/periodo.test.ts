import { describe, expect, it } from 'vitest';
import { esFechaValida, lunesDe, periodoDeUrl, periodosRapidos, quincenaDe, sumarDias, validarPeriodo } from './periodo';

describe('períodos', () => {
  it('la quincena es 1–15 o 16–fin de mes (también en febrero bisiesto)', () => {
    expect(quincenaDe('2026-11-15')).toEqual({ desde: '2026-11-01', hasta: '2026-11-15' });
    expect(quincenaDe('2026-11-16')).toEqual({ desde: '2026-11-16', hasta: '2026-11-30' });
    expect(quincenaDe('2028-02-20')).toEqual({ desde: '2028-02-16', hasta: '2028-02-29' });
  });

  it('los atajos son las dos quincenas y el mes', () => {
    expect(periodosRapidos('2026-11-23')).toEqual([
      { nombre: '1.ª quincena', desde: '2026-11-01', hasta: '2026-11-15' },
      { nombre: '2.ª quincena', desde: '2026-11-16', hasta: '2026-11-30' },
      { nombre: 'Mes', desde: '2026-11-01', hasta: '2026-11-30' },
    ]);
  });

  it('la URL manda; con fechas incompletas o falsas vale la quincena de hoy', () => {
    expect(periodoDeUrl(new URLSearchParams('desde=2026-10-01&hasta=2026-10-31'), '2026-11-23')).toEqual({ desde: '2026-10-01', hasta: '2026-10-31' });
    expect(periodoDeUrl(new URLSearchParams('desde=2026-10-01'), '2026-11-23')).toEqual({ desde: '2026-11-16', hasta: '2026-11-30' });
    expect(periodoDeUrl(new URLSearchParams('desde=2026-02-30&hasta=2026-03-01'), '2026-11-02')).toEqual({ desde: '2026-11-01', hasta: '2026-11-15' });
    expect(esFechaValida('2026-02-30')).toBe(false);
  });

  it('lunes y suma de días sin depender de la zona horaria', () => {
    expect(lunesDe('2026-11-23')).toBe('2026-11-23');
    expect(lunesDe('2026-11-29')).toBe('2026-11-23');
    expect(lunesDe('2026-11-22')).toBe('2026-11-16');
    expect(sumarDias('2026-12-30', 3)).toBe('2027-01-02');
  });

  it('«Desde» posterior a «Hasta» es un error', () => {
    expect(validarPeriodo({ desde: '2026-11-10', hasta: '2026-11-09' })).toMatch(/Desde/);
    expect(validarPeriodo({ desde: '2026-11-10', hasta: '2026-11-10' })).toBeNull();
  });
});

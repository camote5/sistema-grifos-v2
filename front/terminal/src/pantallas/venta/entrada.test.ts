import { describe, expect, it } from 'vitest';
import { esValida, pulsar } from './entrada';
import type { Tecla } from './entrada';

/** Pulsa las teclas en orden, como el operador. */
const escribir = (teclas: Tecla[], modo: 'S' | 'V' = 'S', desde = '') => teclas.reduce((entrada, tecla) => pulsar(entrada, tecla, modo), desde);

describe('pulsar', () => {
  it('escribe dígitos en orden', () => {
    expect(escribir(['1', '0', '0'])).toBe('100');
  });

  it('el punto vale una sola vez y, sin nada escrito, da «0.»', () => {
    expect(escribir(['.'])).toBe('0.');
    expect(escribir(['1', '.', '5', '.', '2'])).toBe('1.52');
  });

  it('el «0» inicial se reemplaza: «05» es «5», y «00» sigue siendo «0»', () => {
    expect(escribir(['0', '5'])).toBe('5');
    expect(escribir(['0', '0', '0'])).toBe('0');
    expect(escribir(['0', '.', '0', '5'])).toBe('0.05');
  });

  it('en soles admite 2 decimales; en volumen, 3', () => {
    expect(escribir(['1', '.', '2', '3', '4'], 'S')).toBe('1.23');
    expect(escribir(['1', '.', '2', '3', '4', '5'], 'V')).toBe('1.234');
  });

  it('admite 7 dígitos como máximo, con o sin decimales', () => {
    expect(escribir(['1', '2', '3', '4', '5', '6', '7', '8'])).toBe('1234567');
    expect(escribir(['1', '2', '3', '4', '5', '.', '6', '7', '8'], 'V')).toBe('12345.67');
  });

  it('«borrar» quita el último carácter y, sin nada, no falla', () => {
    expect(escribir(['1', '.', '5', 'borrar'])).toBe('1.');
    expect(escribir(['1', '.', '5', 'borrar', 'borrar'])).toBe('1');
    expect(escribir(['borrar'])).toBe('');
  });
});

describe('esValida', () => {
  it('vacío, cero y «0.» no valen', () => {
    expect(esValida('', 'S')).toBe(false);
    expect(esValida('0', 'S')).toBe(false);
    expect(esValida('0.', 'S')).toBe(false);
    expect(esValida('0.00', 'S')).toBe(false);
    expect(esValida('0.000', 'V')).toBe(false);
  });

  it('cualquier cifra distinta de cero vale, también «5.» y «0.01»', () => {
    expect(esValida('100', 'S')).toBe(true);
    expect(esValida('5.', 'S')).toBe(true);
    expect(esValida('0.01', 'S')).toBe(true);
    expect(esValida('0.001', 'V')).toBe(true);
  });

  it('más decimales de los del modo no valen (un valor escrito en volumen no sirve en soles)', () => {
    expect(esValida('1.234', 'V')).toBe(true);
    expect(esValida('1.234', 'S')).toBe(false);
  });
});

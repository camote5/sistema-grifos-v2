import { describe, expect, it } from 'vitest';
import { MENSAJE_DE_NIVELES, mismoNivel, validarNivel, validarNiveles } from './niveles';

describe('validarNiveles (crítico < mínimo < capacidad, en decimales exactos)', () => {
  it('un crítico mayor o igual que el mínimo da el mensaje de Django', () => {
    expect(validarNiveles('10000', '2000', '2500')).toBe(MENSAJE_DE_NIVELES);
    expect(validarNiveles('10000', '2000', '2000')).toBe(MENSAJE_DE_NIVELES);
  });

  it('un mínimo mayor o igual que la capacidad también', () => {
    expect(validarNiveles('2000', '2000', '500')).toBe(MENSAJE_DE_NIVELES);
    expect(validarNiveles('1000', '1500', '500')).toBe(MENSAJE_DE_NIVELES);
  });

  it('niveles correctos dan null', () => {
    expect(validarNiveles('10000', '2000', '500')).toBeNull();
    expect(validarNiveles('10000.5', '2000,25', '0')).toBeNull();
  });

  it('compara sin redondear: 2000.001 es mayor que 2000', () => {
    expect(validarNiveles('10000', '2000', '2000.001')).toBe(MENSAJE_DE_NIVELES);
    expect(validarNiveles('10000', '2000.001', '2000')).toBeNull();
  });

  it('un valor mal escrito da su propio mensaje: notación científica, vacío, miles, negativo, 4 decimales', () => {
    expect(validarNiveles('1e4', '2000', '500')).toContain('la capacidad');
    expect(validarNiveles('10000', '', '500')).toContain('el nivel mínimo');
    expect(validarNiveles('10000', '2000', '-5')).toContain('el nivel crítico');
    expect(validarNiveles('10,000', '2000', '500')).toContain('sin separador de miles');
    expect(validarNiveles('10000', '2000.0001', '500')).toContain('hasta 3 decimales');
  });

  it('la capacidad en cero no vale', () => {
    expect(validarNiveles('0', '0', '0')).toBe('La capacidad debe ser mayor que 0');
  });

  it('mismoNivel ignora ceros de más', () => {
    expect(mismoNivel('10000', '10000.000')).toBe(true);
    expect(mismoNivel('10000', '10000.001')).toBe(false);
  });

  it('validarNivel acepta hasta 9 enteros y 3 decimales', () => {
    expect(validarNivel('999999999.999', 'x')).toBeNull();
    expect(validarNivel('1000000000', 'x')).not.toBeNull();
  });
});

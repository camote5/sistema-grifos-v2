import { formatoFechaHora, formatoHora, formatoSoles, formatoVolumen } from './formato';

describe('formatoSoles', () => {
  it('muestra el monto con símbolo, miles y dos decimales', () => {
    expect(formatoSoles('1024.8')).toBe('S/ 1,024.80');
  });

  it('usa un espacio normal entre el símbolo y la cifra', () => {
    expect(formatoSoles('0.1')).toBe('S/ 0.10');
    expect(formatoSoles('0.1')).not.toMatch(/[  ]/);
  });

  it('no pierde exactitud en cifras que number no representa', () => {
    expect(formatoSoles('12345678901234567.89')).toBe('S/ 12,345,678,901,234,567.89');
  });

  it('muestra negativos', () => {
    expect(formatoSoles('-5')).toBe('-S/ 5.00');
  });
});

describe('formatoVolumen', () => {
  it('galones con tres decimales', () => {
    expect(formatoVolumen('4.785', 'GAL')).toBe('4.785 gal');
    expect(formatoVolumen('4.7', 'GAL')).toBe('4.700 gal');
  });

  it('metros cúbicos con dos decimales', () => {
    expect(formatoVolumen('35.2', 'M3')).toBe('35.20 m³');
  });

  it('litros con tres decimales y su sufijo, como los galones', () => {
    expect(formatoVolumen('4.7', 'L')).toBe('4.700 L');
  });

  it('unidades sin decimales', () => {
    expect(formatoVolumen('12', 'UND')).toBe('12 und');
  });

  it('una unidad desconocida se muestra tal cual, sin redondear', () => {
    expect(formatoVolumen('1.5', 'XYZ')).toBe('1.5 XYZ');
  });
});

describe('formatoFechaHora', () => {
  it('usa la zona America/Lima', () => {
    expect(formatoFechaHora('2026-11-22T19:05:00Z')).toBe('22/11/2026 14:05');
  });

  it('Lima va un día atrás pasada la medianoche UTC', () => {
    expect(formatoFechaHora('2026-11-23T03:30:00Z')).toBe('22/11/2026 22:30');
  });
});

describe('formatoFechaHora', () => {
  it('hora de Lima', () => {
    expect(formatoFechaHora('2026-11-22T19:05:00Z')).toBe('22/11/2026 14:05');
  });

  it('sin instante (null o ausente, como lo manda la API) dice «Sin dato», no 1969', () => {
    expect(formatoFechaHora(null)).toBe('Sin dato');
    expect(formatoFechaHora(undefined)).toBe('Sin dato');
  });
});

describe('formatoHora', () => {
  it('muestra solo la hora de Lima, también pasada la medianoche UTC', () => {
    expect(formatoHora('2026-11-24T11:00:00Z')).toBe('06:00');
    expect(formatoHora('2026-11-25T03:30:00Z')).toBe('22:30');
  });

  it('sin instante dice «Sin dato»', () => {
    expect(formatoHora(null)).toBe('Sin dato');
    expect(formatoHora(undefined)).toBe('Sin dato');
  });
});

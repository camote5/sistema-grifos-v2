import { describe, expect, it } from 'vitest';
import { comprobantesACsv } from './csvDelDia';

const base = {
  numeroCompleto: 'F001-00000088',
  fechaEmision: '2026-11-20T15:43:00Z',
  tipo: '01',
  tipoDescripcion: 'Factura',
  clienteNombre: 'Transportes Andinos SAC',
  clienteNumeroDocumento: '20123456789',
  total: 120,
  estado: 'ACEPTADO',
};

describe('comprobantesACsv', () => {
  it('empieza con BOM, lleva la cabecera y una linea por comprobante con fecha de Lima', () => {
    const csv = comprobantesACsv([base]);
    expect(csv.startsWith('\uFEFF')).toBe(true);
    expect(csv.split('\r\n')).toEqual([
      '\uFEFFNúmero,Fecha,Tipo,Cliente,Documento,Total,Estado',
      'F001-00000088,2026-11-20 10:43,Factura,Transportes Andinos SAC,20123456789,120,Aceptado',
      '',
    ]);
  });

  it('sin comprobantes solo trae la cabecera', () => {
    expect(comprobantesACsv([]).split('\r\n')).toEqual(['\uFEFFNúmero,Fecha,Tipo,Cliente,Documento,Total,Estado', '']);
  });

  it('escribe el monto como decimal plano, sin notacion cientifica ni redondeos', () => {
    const csv = comprobantesACsv([{ ...base, total: 0.0000001 }, { ...base, total: 1234.5 }]);
    const [, a, b] = csv.split('\r\n');
    expect(a!.split(',')[5]).toBe('0.0000001');
    expect(b!.split(',')[5]).toBe('1234.5');
  });

  it('entrecomilla comas, comillas y saltos de linea y neutraliza formulas', () => {
    const csv = comprobantesACsv([
      { ...base, clienteNombre: 'Gómez, "Pepe"\nSAC' },
      { ...base, clienteNombre: '=1+1' },
      { ...base, clienteNombre: '@cmd' },
    ]);
    const cuerpo = csv.slice(csv.indexOf('\r\n') + 2);
    expect(cuerpo).toContain('"Gómez, ""Pepe""\nSAC"');
    expect(cuerpo).toContain(",'=1+1,");
    expect(cuerpo).toContain(",'@cmd,");
  });

  it('datos ausentes quedan como campos vacios', () => {
    const csv = comprobantesACsv([{ numeroCompleto: 'B001-00000001' }]);
    expect(csv.split('\r\n')[1]).toBe('B001-00000001,,,,,,');
  });
});

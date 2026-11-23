import { describe, expect, it } from 'vitest';
import type { Reporte } from '../../consultas/useReporte';
import { reporteACsv } from './csv';

function reporte(sobrescribir: Partial<Reporte> = {}): Reporte {
  return {
    periodo: { tipo: 'DIARIO', clave: '2026-11-22', desde: '2026-11-22', hasta: '2026-11-22', estacionId: 1, estacionCodigo: 'EST-1' },
    ventas: { cantidad: 42, anuladas: 1, total: 1024.8, gravada: 868.47, igv: 156.33, porMedioDePago: { EFECTIVO: 800.3, TARJETA: 224.5 }, porComprobante: {} },
    comparacion: { periodoAnterior: '2026-11-21', ventasAnterior: 0, totalAnterior: 0, galonesAnterior: 0 },
    combustible: {
      galones: 245.7,
      porProducto: [
        { codigo: 'D', nombre: 'Diésel B5', galones: 210.5, importe: 900.3, unidad: 'GAL' },
        { codigo: 'GNV', nombre: 'GNV', galones: 35.2, importe: 124.5, unidad: 'M3' },
      ],
      porManguera: [],
      volumenes: [
        { unidad: 'GAL', cantidad: 210.5 },
        { unidad: 'M3', cantidad: 35.2 },
      ],
    },
    operadores: [
      { operador: 'lperez', nombre: 'Luis Pérez', ventas: 30, total: 700, galones: 210.5, terminales: ['T1', 'T2'], volumenes: [{ unidad: 'GAL', cantidad: 210.5 }] },
      { operador: 'mgomez', nombre: 'María Gómez', ventas: 12, total: 324.8, galones: 35.2, terminales: ['T3'], volumenes: [{ unidad: 'M3', cantidad: 35.2 }] },
    ],
    cajas: { cerradas: 1, abiertas: 0, diferenciaTotal: -2, cierres: [{ cajaId: 7, operador: 'lperez', fecha: '2026-11-22', turno: 'Mañana', esperado: 400, contado: 398, diferencia: -2 }] },
    inventario: [],
    comprobantes: { porEstado: {}, notasDeCredito: 0, totalAnulado: 0, rechazados: [] },
    ...sobrescribir,
  };
}

const lineas = (csv: string) => csv.split('\r\n');

describe('reporteACsv', () => {
  it('empieza con el BOM y la cabecera del reporte', () => {
    const csv = reporteACsv(reporte());
    expect(csv.startsWith('﻿')).toBe(true);
    expect(lineas(csv)[0]).toBe('﻿Reporte,DIARIO,2026-11-22,EST-1');
  });

  it('sin estacion dice «Todas las estaciones»', () => {
    const base = reporte();
    const csv = reporteACsv(reporte({ periodo: { ...base.periodo, estacionCodigo: undefined } }));
    expect(lineas(csv)[0]).toBe('﻿Reporte,DIARIO,2026-11-22,Todas las estaciones');
  });

  it('ventas, medios de pago, combustible por producto, operadores y cierres en el orden de Django', () => {
    expect(lineas(reporteACsv(reporte()))).toEqual([
      '﻿Reporte,DIARIO,2026-11-22,EST-1',
      '',
      'Ventas,Anuladas,Total,Gravada,IGV',
      '42,1,1024.8,868.47,156.33',
      '',
      'Medio de pago,Monto',
      'EFECTIVO,800.3',
      'TARJETA,224.5',
      '',
      'Combustible,Cantidad,Unidad,Importe',
      'Diésel B5,210.5,gal,900.3',
      'GNV,35.2,m³,124.5',
      '',
      'Operador,Ventas,Total,gal,L,m³,Terminales',
      'Luis Pérez,30,700,210.5,,,T1 T2',
      'María Gómez,12,324.8,,,35.2,T3',
      '',
      'Caja,Operador,Turno,Esperado,Contado,Diferencia',
      '7,lperez,Mañana,400,398,-2',
      '',
    ]);
  });

  it('escapa las comillas y las comas de un nombre', () => {
    const base = reporte();
    const csv = reporteACsv(
      reporte({ operadores: [{ ...base.operadores![0]!, nombre: 'Grifo "Norte", S.A.' }] }),
    );
    expect(lineas(csv)).toContain('"Grifo ""Norte"", S.A.",30,700,210.5,,,T1 T2');
  });

  it('un operador sin desglose de volumenes pone sus galones en la columna gal', () => {
    const base = reporte();
    const { volumenes: _quitado, ...sinDesglose } = base.operadores![0]!;
    const csv = reporteACsv(reporte({ operadores: [sinDesglose] }));
    expect(lineas(csv)).toContain('Luis Pérez,30,700,210.5,,,T1 T2');
  });

  it('los galones van en gal, los litros en L y los m3 en m³', () => {
    const base = reporte();
    const csv = reporteACsv(
      reporte({
        operadores: [{ ...base.operadores![0]!, volumenes: [{ unidad: 'GAL', cantidad: 5 }, { unidad: 'L', cantidad: 7 }, { unidad: 'M3', cantidad: 9 }] }],
      }),
    );
    expect(lineas(csv)).toContain('Luis Pérez,30,700,5,7,9,T1 T2');
  });

  it('un texto que empieza con = + - @ no se toma por formula', () => {
    const base = reporte();
    const csv = reporteACsv(reporte({ operadores: [{ ...base.operadores![0]!, nombre: '=SUMA(A1)' }] }));
    expect(lineas(csv)).toContain("'=SUMA(A1),30,700,210.5,,,T1 T2");
  });

  it('un periodo sin datos da solo los encabezados y ceros, sin romper', () => {
    const base = reporte();
    const vacio = reporte({
      ventas: { cantidad: 0, anuladas: 0, total: 0, gravada: 0, igv: 0, porMedioDePago: {}, porComprobante: {} },
      combustible: { galones: 0, porProducto: [], porManguera: [], volumenes: [] },
      operadores: [],
      cajas: { cerradas: 0, abiertas: 0, diferenciaTotal: 0, cierres: [] },
      periodo: base.periodo,
    });
    const filas = lineas(reporteACsv(vacio));
    expect(filas).toContain('0,0,0,0,0');
    expect(filas).toContain('Operador,Ventas,Total,gal,L,m³,Terminales');
  });
});

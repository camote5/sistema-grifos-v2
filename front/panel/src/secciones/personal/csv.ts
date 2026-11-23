import { celda, texto } from '../../componentes/csv';
import type { ResumenDeTrabajador } from '../../consultas/usePersonal';

const BOM = '﻿';
const SALTO = '\r\n';
const COLUMNAS = [
  'Trabajador',
  'DNI',
  'Usuario',
  'Días programados',
  'Días trabajados',
  'Días faltados',
  'Min. programados',
  'Min. trabajados',
  'Min. extra',
  'Min. en falta',
  'Min. de tardanza',
  'Tardanzas',
  'Promedio min/día',
  'Calificación',
];

/** El resumen del período para planillas (UTF-8 con BOM, como el CSV de Django); los números son los de la API. */
export function resumenACsv(desde: string, hasta: string, filas: ReadonlyArray<ResumenDeTrabajador>): string {
  const lineas = [
    ['Período', desde, hasta],
    COLUMNAS,
    ...filas.map((f) => [
      texto(f.nombre),
      texto(f.dni),
      texto(f.usuario),
      String(f.diasProgramados ?? ''),
      String(f.diasTrabajados ?? ''),
      String(f.diasFaltados ?? ''),
      String(f.minutosProgramados ?? ''),
      String(f.minutosTrabajados ?? ''),
      String(f.minutosExtra ?? ''),
      String(f.minutosFalta ?? ''),
      String(f.minutosTardanza ?? ''),
      String(f.tardanzas ?? ''),
      String(f.promedioMinutosPorDia ?? ''),
      texto(f.calificacion),
    ]),
  ];
  return BOM + lineas.map((linea) => linea.map(celda).join(',')).join(SALTO) + SALTO;
}

/** Textos y colores de la venta que salen del nombre o la unidad de un combustible. */

/** La unidad como se escribe junto al precio y al volumen: GAL → «gal», M3 → «m³». */
export function unidadCorta(unidad: string | undefined): string {
  switch (unidad) {
    case 'GAL':
      return 'gal';
    case 'M3':
      return 'm³';
    case 'L':
      return 'L';
    default:
      return unidad ?? '';
  }
}

export type TonoDeInsignia = 'glp' | 'regular' | 'premium' | 'gnv' | 'otro';

/** El color de la insignia de un combustible por su nombre (prototipo Main); los demás, gris azulado. */
export function tonoDeInsignia(nombre: string | undefined): TonoDeInsignia {
  switch ((nombre ?? '').trim().toLowerCase()) {
    case 'glp':
      return 'glp';
    case 'regular':
      return 'regular';
    case 'premium':
      return 'premium';
    case 'gnv':
      return 'gnv';
    default:
      return 'otro';
  }
}

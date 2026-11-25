// Formato de montos, volúmenes y fechas para mostrar en pantalla.
// La API manda los decimales como número JSON (BigDecimal de Jackson); aquí solo se convierten a texto
// para mostrarlos, sin aritmética (exacto hasta 15 cifras). Si algún día se calculan montos, se pide texto a la API.

const LOCALE = 'es-PE';
const ZONA = 'America/Lima';

// Intl separa el símbolo de la cifra con un espacio no separable (U+00A0 o U+202F según el motor).
// Se normaliza a un espacio normal para que el texto visible y las pruebas sean iguales en todos.
const ESPACIOS_ESPECIALES = /[  ]/g;

// `Intl.NumberFormat.format` acepta texto decimal (ES2023.Intl) y lo formatea sin pasar por `number`.
// El tipo exige un literal numérico; la API garantiza que el texto lo es (decimal exacto).
type TextoDecimal = `${number}`;
const decimal = (texto: string): TextoDecimal => texto as TextoDecimal;

const soles = new Intl.NumberFormat(LOCALE, { style: 'currency', currency: 'PEN' });

/** `"1024.8"` -> `"S/ 1,024.80"`. */
export function formatoSoles(texto: string): string {
  return soles.format(decimal(texto)).replace(ESPACIOS_ESPECIALES, ' ');
}

function numero(decimales: number): Intl.NumberFormat {
  return new Intl.NumberFormat(LOCALE, { minimumFractionDigits: decimales, maximumFractionDigits: decimales });
}

// Unidades que manda la API (CHECK de la migración V9): decimales y sufijo de cada una.
const UNIDADES: Readonly<Record<string, { formato: Intl.NumberFormat; sufijo: string }>> = {
  GAL: { formato: numero(3), sufijo: 'gal' },
  L: { formato: numero(3), sufijo: 'L' },
  M3: { formato: numero(2), sufijo: 'm³' },
  UND: { formato: numero(0), sufijo: 'und' },
};

/** `("4.785", "GAL")` -> `"4.785 gal"`; `("35.2", "M3")` -> `"35.20 m³"`. Unidad desconocida: se muestra tal cual. */
export function formatoVolumen(texto: string, unidad: string): string {
  const conocida = UNIDADES[unidad];
  if (conocida === undefined) {
    return `${texto} ${unidad}`;
  }
  return `${conocida.formato.format(decimal(texto))} ${conocida.sufijo}`;
}

const fechaHora = new Intl.DateTimeFormat(LOCALE, {
  timeZone: ZONA,
  day: '2-digit',
  month: '2-digit',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
});

/** Instante ISO 8601 -> `"22/11/2026 14:05"` en hora de Lima. Sin instante (la API manda `null`) -> «Sin dato». */
export function formatoFechaHora(iso: string | null | undefined): string {
  if (iso == null) return 'Sin dato';
  const partes = Object.fromEntries(fechaHora.formatToParts(new Date(iso)).map((p) => [p.type, p.value]));
  return `${partes['day']}/${partes['month']}/${partes['year']} ${partes['hour']}:${partes['minute']}`;
}

const hora = new Intl.DateTimeFormat(LOCALE, { timeZone: ZONA, hour: '2-digit', minute: '2-digit', hourCycle: 'h23' });

/** Instante ISO 8601 -> `"06:00"` en hora de Lima. Sin instante (la API manda `null`) -> «Sin dato». */
export function formatoHora(iso: string | null | undefined): string {
  if (iso == null) return 'Sin dato';
  const partes = Object.fromEntries(hora.formatToParts(new Date(iso)).map((p) => [p.type, p.value]));
  return `${partes['hour']}:${partes['minute']}`;
}

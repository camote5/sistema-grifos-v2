import { formatoFechaHora, formatoSoles, formatoVolumen } from '@grifo/compartido/ui';

// Decimales en texto plano, con 20 dígitos de fracción como máximo y sin separador de miles.
const PLANO = new Intl.NumberFormat('en-US', { useGrouping: false, maximumFractionDigits: 20 });

/**
 * La API manda montos y volúmenes como números JSON (el esquema los tipa `number`). Los formateadores
 * compartidos reciben texto decimal, así que aquí se pasa el número a su texto plano: nunca notación
 * científica (`1e-7` -> `"0.0000001"`) y sin aritmética con el valor. Ausente o no finito -> `null`.
 */
export function decimal(valor: number | string | null | undefined): string | null {
  if (valor === null || valor === undefined) return null;
  if (typeof valor === 'string') return valor.trim() === '' ? null : valor;
  if (!Number.isFinite(valor)) return null;
  return valor === 0 ? '0' : PLANO.format(valor);
}

/** `EFECTIVO` -> `Efectivo`. */
export function etiqueta(codigo: string | undefined): string {
  if (!codigo) return '';
  return codigo.charAt(0).toUpperCase() + codigo.slice(1).toLowerCase().replaceAll('_', ' ');
}

export const SIN_DATO = 'Sin dato';

const aCentimos = (monto: number): number => (Number.isFinite(monto) ? Math.round(monto * 100) : 0);

/**
 * Porcentaje de cada monto sobre el total, solo para mostrar: enteros que suman 100 (método del mayor
 * resto) calculados sobre céntimos enteros. Si el total es 0, todos 0. No altera ningún monto mostrado.
 */
export function porcentajes(montos: number[]): number[] {
  const centimos = montos.map((m) => Math.max(0, aCentimos(m)));
  const total = centimos.reduce((a, b) => a + b, 0);
  if (total === 0) return centimos.map(() => 0);
  const base = centimos.map((c) => Math.floor((c * 100) / total));
  const resto = centimos.map((c, i) => ({ i, resto: (c * 100) % total }));
  resto.sort((a, b) => b.resto - a.resto || a.i - b.i);
  const faltan = 100 - base.reduce((a, b) => a + b, 0);
  for (const { i } of resto.slice(0, faltan)) base[i] = (base[i] ?? 0) + 1;
  return base;
}

/** Ticket promedio en soles con dos decimales, calculado en céntimos enteros; `null` sin transacciones. */
export function promedio(total: number, cantidad: number): number | null {
  if (!Number.isFinite(total) || !Number.isFinite(cantidad) || cantidad <= 0) return null;
  return Math.round(aCentimos(total) / cantidad) / 100;
}

const ZONA = 'America/Lima';
const diaDeLaSemana = new Intl.DateTimeFormat('es-PE', { timeZone: ZONA, weekday: 'long', day: 'numeric', month: 'long' });
const horaMinuto = new Intl.DateTimeFormat('es-PE', { timeZone: ZONA, hour: '2-digit', minute: '2-digit', hourCycle: 'h23' });

/** `Jueves 20 de noviembre`: el día de hoy en Lima, con la primera letra en mayúscula. */
export function fechaDeHoy(ahora: Date = new Date()): string {
  if (Number.isNaN(ahora.getTime())) return '';
  const partes = Object.fromEntries(diaDeLaSemana.formatToParts(ahora).map((p) => [p.type, p.value]));
  const texto = `${partes['weekday']} ${partes['day']} de ${partes['month']}`;
  return texto.charAt(0).toUpperCase() + texto.slice(1);
}

/** Instante ISO 8601 -> `"06:00"` en hora de Lima; una fecha inválida da `""`, nunca lanza. */
export function horaDeLima(iso: string): string {
  const fecha = new Date(iso);
  if (Number.isNaN(fecha.getTime())) return '';
  const partes = Object.fromEntries(horaMinuto.formatToParts(fecha).map((p) => [p.type, p.value]));
  return `${partes['hour']}:${partes['minute']}`;
}

/**
 * La diferencia de una caja con el signo que manda la API: `Cuadra`, `Sobran S/ x` o `Faltan S/ x`.
 * Sin aritmética: el signo se lee del texto decimal y el monto es el mismo texto sin el signo.
 */
export function textoDeDiferencia(diferencia: number | string | null | undefined): string | null {
  const texto = decimal(diferencia);
  if (texto === null) return null;
  if (Number(texto) === 0) return 'Cuadra';
  return texto.startsWith('-') ? `Faltan ${formatoSoles(texto.slice(1))}` : `Sobran ${formatoSoles(texto)}`;
}

const MENSAJE_EFECTIVO = 'Escribe el efectivo contado con números, por ejemplo 125.50';
const MENSAJE_MILES = 'Escribe el monto sin separador de miles, por ejemplo 1500.50';
const MENSAJE_LIMITE = 'Hasta 10 enteros y 2 decimales';

/** Lo que escribió la persona, listo para enviar: sin espacios y con punto decimal (acepta la coma). Sigue siendo texto. */
export function efectivoComoTexto(texto: string): string {
  return texto.trim().replace(',', '.');
}

/**
 * Valida el efectivo contado que se escribe (misma regla que la API: de 0, hasta 10 enteros y 2
 * decimales). Devuelve el mensaje de error o `null` si es válido. El valor nunca pasa por `number`.
 */
export function validarEfectivo(texto: string): string | null {
  const limpio = efectivoComoTexto(texto);
  // «1,500» y «1,500.50»: la coma separa miles, no decimales (la coma decimal lleva 1 o 2 cifras).
  if (/^\d{1,3}(,\d{3})+(\.\d+)?$/.test(texto.trim())) return MENSAJE_MILES;
  if (/^\d{1,10}(\.\d{1,2})?$/.test(limpio)) return null;
  return /^\d+(\.\d+)?$/.test(limpio) ? MENSAJE_LIMITE : MENSAJE_EFECTIVO;
}

const mayuscula = (texto: string): string => texto.charAt(0).toUpperCase() + texto.slice(1);

/**
 * Valida un monto escrito en soles (límite, pago, tope): hasta 10 enteros y 2 decimales, con punto o coma
 * decimal, sin separador de miles. `nombre` es lo que se nombra en el mensaje («el monto», «el límite»);
 * con `positivo` el cero no vale. Devuelve el mensaje o `null`; el valor nunca pasa por `number`.
 */
export function validarMonto(texto: string, nombre: string, { positivo = false }: { positivo?: boolean } = {}): string | null {
  const limpio = efectivoComoTexto(texto);
  if (/^\d{1,3}(,\d{3})+(\.\d+)?$/.test(texto.trim())) return `Escribe ${nombre} sin separador de miles, por ejemplo 1500.50`;
  if (!/^\d+(\.\d+)?$/.test(limpio)) return `Escribe ${nombre} con números, por ejemplo 125.50`;
  if (!/^\d{1,10}(\.\d{1,2})?$/.test(limpio)) return `${mayuscula(nombre)} admite hasta 10 enteros y 2 decimales`;
  if (positivo && /^0+(\.0+)?$/.test(limpio)) return `${mayuscula(nombre)} debe ser mayor que cero`;
  return null;
}

/** Totales por unidad de la API -> `1,024.80 gal · 35.20 m³` (galones y m³ no se suman). Sin desglose, los galones. */
export function textoDeVolumenes(
  volumenes: ReadonlyArray<{ unidad?: string | null | undefined; cantidad?: number | null | undefined }> | null | undefined,
  galones: number | null | undefined,
): string {
  if (volumenes === null || volumenes === undefined || volumenes.length === 0) {
    return formatoVolumen(decimal(galones) ?? '0', 'GAL');
  }
  return volumenes.map((v) => formatoVolumen(decimal(v.cantidad) ?? '0', v.unidad ?? 'GAL')).join(' · ');
}

/** Hoy en Lima como `AAAA-MM-DD` (el formato `en-CA` ya es ese). */
export function hoyEnLima(): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'America/Lima' }).format(new Date());
}

const SIMBOLOS_DE_UNIDAD: Readonly<Record<string, string>> = { GAL: 'gal', L: 'L', M3: 'm³', UND: 'und' };

/** `GAL` -> `gal`, `M3` -> `m³`; una unidad que no se conoce se muestra tal cual. */
export function simboloDeUnidad(unidad: string | null | undefined): string {
  const codigo = unidad ?? 'GAL';
  return SIMBOLOS_DE_UNIDAD[codigo] ?? codigo;
}

/** Instante de la API en hora de Lima, o «—» si la API manda `null` (nunca se formatea un nulo). */
export function fechaOGuion(iso: string | null | undefined): string {
  return iso == null ? '—' : formatoFechaHora(iso);
}

// Períodos de fechas (AAAA-MM-DD) de Personal, la ficha y las anomalías. Como Django: sin fechas en la URL,
// la quincena actual; atajos de 1.ª y 2.ª quincena y mes completo. Solo fechas de calendario, sin horas.

export type Periodo = { desde: string; hasta: string };

const FECHA = /^\d{4}-\d{2}-\d{2}$/;

const aUtc = (iso: string): Date => {
  const [anio, mes, dia] = iso.split('-').map(Number) as [number, number, number];
  return new Date(Date.UTC(anio, mes - 1, dia));
};
const aIso = (fecha: Date): string => fecha.toISOString().slice(0, 10);

/** ¿Es una fecha de calendario real (no `2026-02-30`)? */
export function esFechaValida(texto: string | null | undefined): texto is string {
  return texto != null && FECHA.test(texto) && aIso(aUtc(texto)) === texto;
}

export function sumarDias(iso: string, dias: number): string {
  const fecha = aUtc(iso);
  fecha.setUTCDate(fecha.getUTCDate() + dias);
  return aIso(fecha);
}

/** El lunes de la semana de esa fecha. */
export function lunesDe(iso: string): string {
  return sumarDias(iso, -((aUtc(iso).getUTCDay() + 6) % 7));
}

function ultimoDiaDelMes(iso: string): string {
  const fecha = aUtc(iso);
  return aIso(new Date(Date.UTC(fecha.getUTCFullYear(), fecha.getUTCMonth() + 1, 0)));
}

const conDia = (iso: string, dia: string): string => `${iso.slice(0, 8)}${dia}`;

/** La quincena del día: del 1 al 15 o del 16 al fin de mes. */
export function quincenaDe(iso: string): Periodo {
  return Number(iso.slice(8, 10)) <= 15
    ? { desde: conDia(iso, '01'), hasta: conDia(iso, '15') }
    : { desde: conDia(iso, '16'), hasta: ultimoDiaDelMes(iso) };
}

/** Atajos del selector: primera y segunda quincena y mes completo del mes de `hoy`. */
export function periodosRapidos(hoy: string): Array<Periodo & { nombre: string }> {
  const fin = ultimoDiaDelMes(hoy);
  return [
    { nombre: '1.ª quincena', desde: conDia(hoy, '01'), hasta: conDia(hoy, '15') },
    { nombre: '2.ª quincena', desde: conDia(hoy, '16'), hasta: fin },
    { nombre: 'Mes', desde: conDia(hoy, '01'), hasta: fin },
  ];
}

/** El período de `?desde=&hasta=`; si falta alguna o no es fecha, la quincena de `hoy`. */
export function periodoDeUrl(parametros: URLSearchParams, hoy: string): Periodo {
  const desde = parametros.get('desde');
  const hasta = parametros.get('hasta');
  return esFechaValida(desde) && esFechaValida(hasta) ? { desde, hasta } : quincenaDe(hoy);
}

/** Mensaje si el período está al revés (las fechas AAAA-MM-DD se comparan como texto); `null` si está bien. */
export function validarPeriodo({ desde, hasta }: Periodo): string | null {
  return desde > hasta ? 'La fecha «Desde» no puede ser posterior a «Hasta».' : null;
}

/** `2026-11-23` -> `23/11/2026`. */
export function fechaCorta(iso: string): string {
  return iso.split('-').reverse().join('/');
}

/** La venta anterior que se parece a la que se quiere registrar (409 `VENTA_PARECIDA`). */
export type VentaParecida = {
  ventaId: number;
  /** Número completo del comprobante de esa venta; nulo si no tiene. */
  comprobante: string | null;
  fechaHora: string;
  total: number;
  haceSegundos: number;
};

/** Error de la API construido desde el ProblemDetail (RFC 7807) que devuelve Spring. */
export class ErrorDeApi extends Error {
  readonly estado: number;
  readonly titulo: string;
  readonly detalle: string;
  /** Mensajes por campo de un 400 de validación (`errores` del ProblemDetail); vacío si no los trae. */
  readonly errores: Readonly<Record<string, string>>;
  /** Identificador estable de la regla de negocio (p. ej. `PAGOS_NO_SUMAN`), si la API lo manda. */
  readonly codigo: string | undefined;
  /** La venta anterior de un 409 `VENTA_PARECIDA`; indefinida si la API no la manda o llega incompleta. */
  readonly parecida: VentaParecida | undefined;

  constructor(estado: number, titulo: string, detalle: string, errores: Readonly<Record<string, string>> = {}, codigo?: string, parecida?: VentaParecida) {
    super(detalle);
    this.name = 'ErrorDeApi';
    this.estado = estado;
    this.titulo = titulo;
    this.detalle = detalle;
    this.errores = errores;
    this.codigo = codigo;
    this.parecida = parecida;
  }
}

type Resultado<T> = { data?: T; error?: unknown; response: Response };

const DETALLE_GENERICO = 'No se pudo completar la operación; inténtalo de nuevo';

function texto(valor: unknown): string | undefined {
  return typeof valor === 'string' && valor.trim() !== '' ? valor : undefined;
}

/** Solo los pares campo -> mensaje de texto; cualquier otra forma de `errores` se ignora. */
function erroresPorCampo(valor: unknown): Record<string, string> {
  if (typeof valor !== 'object' || valor === null) return {};
  return Object.fromEntries(Object.entries(valor).filter((par): par is [string, string] => texto(par[1]) !== undefined));
}

/** La venta parecida del ProblemDetail, solo si trae todos sus datos (el comprobante puede ser nulo). */
function ventaParecida(valor: unknown): VentaParecida | undefined {
  if (typeof valor !== 'object' || valor === null) return undefined;
  const { ventaId, comprobante, fechaHora, total, haceSegundos } = valor as Record<string, unknown>;
  if (typeof ventaId !== 'number' || typeof total !== 'number' || typeof haceSegundos !== 'number' || typeof fechaHora !== 'string') return undefined;
  return { ventaId, comprobante: texto(comprobante) ?? null, fechaHora, total, haceSegundos };
}

/** Devuelve `data` del resultado de openapi-fetch o lanza `ErrorDeApi` si la API respondió con error. */
export function exigir<T>(resultado: Resultado<T>): T {
  if (resultado.error === undefined && resultado.response.ok) {
    return resultado.data as T;
  }
  const problema = (typeof resultado.error === 'object' && resultado.error !== null ? resultado.error : {}) as Record<
    string,
    unknown
  >;
  const estado = resultado.response.status;
  throw new ErrorDeApi(
    estado,
    texto(problema.title) ?? resultado.response.statusText,
    texto(problema.detail) ?? DETALLE_GENERICO,
    erroresPorCampo(problema.errores),
    texto(problema.codigo),
    ventaParecida(problema.parecida),
  );
}

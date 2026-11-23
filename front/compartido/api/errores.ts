/** Error de la API construido desde el ProblemDetail (RFC 7807) que devuelve Spring. */
export class ErrorDeApi extends Error {
  readonly estado: number;
  readonly titulo: string;
  readonly detalle: string;

  constructor(estado: number, titulo: string, detalle: string) {
    super(detalle);
    this.name = 'ErrorDeApi';
    this.estado = estado;
    this.titulo = titulo;
    this.detalle = detalle;
  }
}

type Resultado<T> = { data?: T; error?: unknown; response: Response };

const DETALLE_GENERICO = 'No se pudo completar la operación; inténtalo de nuevo';

function texto(valor: unknown): string | undefined {
  return typeof valor === 'string' && valor.trim() !== '' ? valor : undefined;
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
  );
}

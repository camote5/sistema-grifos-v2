import { Boton, Campo } from '@grifo/compartido/ui';
import { mensajeDeError } from '../../componentes/Aviso';
import { simboloDeUnidad } from '../../componentes/texto';
import type { useCatalogoDeCombustibles } from '../../consultas/useCatalogoDeCombustibles';
import './combustibles.css';

type ElegirCombustibleProps = {
  catalogo: ReturnType<typeof useCatalogoDeCombustibles>;
  /** Clave elegida; vacío si todavía no se eligió. */
  clave: string;
  onElegir: (clave: string) => void;
  error?: string | undefined;
};

/**
 * El combustible se toma del catálogo: se elige uno de los que aún no están habilitados y se ven, solo
 * lectura, su unidad, su código y su letra de ramal. Sirve a «Nuevo producto» y al enlace del detalle.
 */
export function ElegirCombustible({ catalogo, clave, onElegir, error }: ElegirCombustibleProps) {
  if (catalogo.isError) {
    return (
      <div role="alert" className="panel-error">
        <p>{mensajeDeError(catalogo.error, 'No se pudo cargar el catálogo de combustibles')}</p>
        <Boton onClick={() => void catalogo.refetch()}>Reintentar</Boton>
      </div>
    );
  }
  if (catalogo.data === undefined) return <p aria-busy="true">Cargando el catálogo…</p>;
  const libres = catalogo.data.filter((c) => c.habilitado !== true);
  if (libres.length === 0) return <p>Todos los combustibles del catálogo ya están habilitados</p>;
  const elegido = libres.find((c) => c.clave === clave);
  return (
    <>
      <Campo etiqueta="Combustible" {...(error !== undefined && { error })}>
        <select name="combustible" value={clave} onChange={(e) => onElegir(e.target.value)}>
          <option value="">Elige un combustible</option>
          {libres.map((c) => (
            <option key={c.clave} value={c.clave}>
              {c.nombre}
            </option>
          ))}
        </select>
      </Campo>
      {elegido !== undefined && (
        <dl className="combustibles-catalogo" role="group" aria-label="Datos del catálogo">
          <div>
            <dt>Unidad</dt>
            <dd>{simboloDeUnidad(elegido.unidad)}</dd>
          </div>
          <div>
            <dt>Código</dt>
            <dd>{elegido.codigo}</dd>
          </div>
          <div>
            <dt>Letra de ramal</dt>
            <dd>{elegido.letraRamal}</dd>
          </div>
        </dl>
      )}
    </>
  );
}

/** ¿Queda algún combustible del catálogo sin habilitar? Mientras carga o falla, no. */
export function hayPorHabilitar(catalogo: ReturnType<typeof useCatalogoDeCombustibles>): boolean {
  return catalogo.data?.some((c) => c.habilitado !== true) === true;
}

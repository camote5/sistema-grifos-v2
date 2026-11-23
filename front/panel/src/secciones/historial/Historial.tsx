import { Boton, Campo, Pastilla, Tabla, formatoFechaHora } from '@grifo/compartido/ui';
import { useSearchParams } from 'react-router';
import { mensajeDeError } from '../../componentes/Aviso';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { LIMITE_MAXIMO, LIMITE_POR_DEFECTO, useHistorial } from '../../consultas/useHistorial';
import type { CambioDeConfiguracion } from '../../consultas/useHistorial';
import './historial.css';

/** Las entidades que ofrece el filtro (las de Django; la programación tiene su propio historial). */
const ENTIDADES: ReadonlyArray<{ codigo: string; nombre: string }> = [
  { codigo: 'ISLA', nombre: 'Islas' },
  { codigo: 'SURTIDOR', nombre: 'Surtidores' },
  { codigo: 'MANGUERA', nombre: 'Mangueras' },
  { codigo: 'TANQUE', nombre: 'Tanques' },
  { codigo: 'PRODUCTO', nombre: 'Combustibles' },
];

const PASO = 100;

function Accion({ accion }: { accion: string | undefined }) {
  if (accion === 'CREAR') return <Pastilla tono="verde">Registro</Pastilla>;
  if (accion === 'MODIFICAR') return <Pastilla tono="azul">Modificación</Pastilla>;
  if (accion === 'ELIMINAR') return <Pastilla tono="rojo">Eliminación</Pastilla>;
  return <Pastilla>{accion ?? '—'}</Pastilla>;
}

const comoObjeto = (valor: unknown): Record<string, unknown> =>
  typeof valor === 'object' && valor !== null && !Array.isArray(valor) ? (valor as Record<string, unknown>) : {};

/** Un valor del JSON para leerlo: `null` es «—»; un objeto, su JSON. */
const texto = (valor: unknown): string =>
  valor === null || valor === undefined ? '—' : typeof valor === 'object' ? JSON.stringify(valor) : String(valor);

/** Antes y después campo por campo: modificar marca lo que cambió, registrar muestra lo nuevo, eliminar lo que había. */
function Datos({ cambio }: { cambio: CambioDeConfiguracion }) {
  const antes = comoObjeto(cambio.antes);
  const despues = comoObjeto(cambio.despues);
  const campos = [...new Set([...Object.keys(antes), ...Object.keys(despues)])];
  return (
    <details className="historial-datos">
      <summary>
        Ver datos<span className="g-solo-lector"> del cambio {cambio.id}</span>
      </summary>
      <ul>
        {campos.map((campo) => (
          <li key={campo}>
            <span className="historial-campo">{campo}:</span>{' '}
            {cambio.accion === 'MODIFICAR' && texto(antes[campo]) !== texto(despues[campo]) ? (
              <>
                <s>{texto(antes[campo])}</s> → <strong>{texto(despues[campo])}</strong>
              </>
            ) : cambio.accion === 'ELIMINAR' ? (
              texto(antes[campo])
            ) : (
              texto(despues[campo])
            )}
          </li>
        ))}
      </ul>
    </details>
  );
}

/** Quién registró, corrigió o eliminó la configuración, con los datos antes y después. Filtros y cantidad viven en la URL. */
export function Historial() {
  const [parametros, fijarParametros] = useSearchParams();
  const pedida = parametros.get('entidad');
  const entidad = ENTIDADES.some((e) => e.codigo === pedida) ? (pedida ?? undefined) : undefined;
  const textoLimite = parametros.get('limite');
  // Un entero de la URL se acota a 1..500 antes de pedirlo (la API no responde bien a otro valor); lo que no es entero se ignora.
  const limite =
    textoLimite !== null && /^-?\d+$/.test(textoLimite)
      ? Math.min(Math.max(Number(textoLimite), 1), LIMITE_MAXIMO)
      : LIMITE_POR_DEFECTO;
  const consulta = useHistorial({ ...(entidad !== undefined && { entidad }), limite });
  const cambios = consulta.data;

  const hayMas = cambios !== undefined && !consulta.isError && cambios.length >= limite && limite < LIMITE_MAXIMO;
  const enElMaximo = cambios !== undefined && !consulta.isError && cambios.length >= LIMITE_MAXIMO && limite >= LIMITE_MAXIMO;

  return (
    <div className="historial">
      <CabeceraDePagina
        titulo="Historial de cambios"
        subtitulo="Quién registró, corrigió o eliminó islas, surtidores, mangueras, tanques y combustibles. Un error de registro se corrige solo en la primera hora y mientras no tenga movimientos."
      />
      <search>
        {/* Sin estado propio: nada se aplica hasta «Filtrar»; al cambiar la URL la `key` recrea el campo con lo aplicado. */}
        <form
          key={entidad ?? ''}
          className="g-tarjeta historial-filtros"
          aria-label="Filtros del historial"
          method="get"
          onSubmit={(evento) => {
            evento.preventDefault();
            const elegida = new FormData(evento.currentTarget).get('entidad');
            // Un filtro nuevo vuelve a la cantidad por defecto.
            fijarParametros(typeof elegida === 'string' && elegida !== '' ? { entidad: elegida } : {});
          }}
        >
          <Campo etiqueta="Mostrar">
            <select name="entidad" defaultValue={entidad ?? ''}>
              <option value="">Todo</option>
              {ENTIDADES.map((e) => (
                <option key={e.codigo} value={e.codigo}>
                  {e.nombre}
                </option>
              ))}
            </select>
          </Campo>
          <Boton type="submit" variante="primario">
            Filtrar
          </Boton>
        </form>
      </search>
      {consulta.isError ? (
        <div role="alert" className="panel-error">
          <p>{mensajeDeError(consulta.error, 'No se pudo cargar el historial')}</p>
          <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
        </div>
      ) : cambios === undefined ? (
        <p aria-busy="true">Cargando…</p>
      ) : (
        <>
          <Tabla
            nombre="Historial de cambios"
            filas={cambios}
            clave={(c) => c.id ?? 0}
            vacio="Sin cambios registrados."
            columnas={[
              { clave: 'fecha', titulo: 'Fecha', encabezadoDeFila: true, celda: (c) => formatoFechaHora(c.fechaHora) },
              { clave: 'usuario', titulo: 'Usuario', celda: (c) => c.usuario },
              { clave: 'accion', titulo: 'Acción', celda: (c) => <Accion accion={c.accion} /> },
              { clave: 'detalle', titulo: 'Detalle', celda: (c) => c.descripcion },
              { clave: 'datos', titulo: 'Datos', celda: (c) => <Datos cambio={c} /> },
            ]}
          />
          <div className="historial-pie">
            {hayMas && (
              <Boton
                disabled={consulta.isFetching}
                onClick={() =>
                  fijarParametros((previos) => {
                    const siguientes = new URLSearchParams(previos);
                    siguientes.set('limite', String(Math.min(limite + PASO, LIMITE_MAXIMO)));
                    return siguientes;
                  })
                }
              >
                Cargar anteriores
              </Boton>
            )}
            {enElMaximo && <p>Se muestran los últimos {LIMITE_MAXIMO} cambios.</p>}
          </div>
        </>
      )}
    </div>
  );
}

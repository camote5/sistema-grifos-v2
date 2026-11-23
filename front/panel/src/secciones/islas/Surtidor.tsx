import { Boton, Pastilla, Tabla } from '@grifo/compartido/ui';
import { BotonEliminar } from '../../componentes/BotonEliminar';
import { operar } from '../../componentes/Aviso';
import type { Isla, Manguera, Surtidor as SurtidorDeApi } from '../../consultas/useIslas';
import { FormularioManguera } from './FormularioManguera';
import type { Operaciones } from './operaciones';

const MANGUERAS_POR_SURTIDOR = 6;

type Posicion = { codigo: string; manguera: Manguera | undefined };

/** Las 6 posiciones del bloque del surtidor (el S2 lleva de la 7 a la 12), con su manguera o libres. */
function posiciones(isla: Isla, surtidor: SurtidorDeApi): Posicion[] {
  const primero = MANGUERAS_POR_SURTIDOR * ((surtidor.numero ?? 1) - 1) + 1;
  const porNumero = new Map((surtidor.mangueras ?? []).map((m) => [m.numero, m]));
  const islaCorta = isla.numero ? String(isla.numero) : (isla.codigo ?? '').replace(/^I-/, '');
  return Array.from({ length: MANGUERAS_POR_SURTIDOR }, (_, i) => ({
    codigo: `M-${primero + i}-${islaCorta}`,
    manguera: porNumero.get(primero + i),
  }));
}

type SurtidorProps = { isla: Isla; surtidor: SurtidorDeApi; esAdmin: boolean; operaciones: Operaciones };

export function Surtidor({ isla, surtidor, esAdmin, operaciones }: SurtidorProps) {
  const { acciones, avisar, ramales, ocupado } = operaciones;
  const islaId = isla.id ?? 0;
  const surtidorId = surtidor.id ?? 0;
  const mangueras = surtidor.mangueras ?? [];
  const activo = surtidor.activo === true;
  const nombre = surtidor.codigo ?? '';
  const ramalDe = (id: number | undefined) => ramales.find((r) => r.id === id)?.codigo ?? '';

  const columnas = [
    { clave: 'manguera', titulo: 'Manguera', encabezadoDeFila: true, celda: (p: Posicion) => p.manguera?.codigo ?? p.codigo },
    { clave: 'ramal', titulo: 'Ramal', celda: (p: Posicion) => (p.manguera ? (p.manguera.ramalCodigo ?? '—') : 'Libre') },
    { clave: 'producto', titulo: 'Producto', celda: (p: Posicion) => p.manguera?.productoNombre ?? '—' },
    { clave: 'tanque', titulo: 'Tanque', celda: (p: Posicion) => p.manguera?.tanqueCodigo ?? '—' },
    {
      clave: 'estado',
      titulo: 'Estado',
      celda: (p: Posicion) =>
        p.manguera ? (
          <Pastilla tono={p.manguera.activo ? 'verde' : 'gris'}>{p.manguera.activo ? 'Activa' : 'Inactiva'}</Pastilla>
        ) : (
          '—'
        ),
    },
    ...(esAdmin
      ? [{ clave: 'acciones', titulo: 'Acciones', celda: (p: Posicion) => (p.manguera ? celdaDeAcciones(p.manguera) : null) }]
      : []),
  ];

  function celdaDeAcciones(manguera: Manguera) {
    const id = manguera.id ?? 0;
    const codigo = manguera.codigo ?? '';
    const activa = manguera.activo === true;
    return (
      <div className="islas-acciones">
        <Boton
          variante={activa ? 'peligro' : 'secundario'}
          disabled={ocupado}
          aria-label={`${activa ? 'Desactivar' : 'Activar'} manguera ${codigo}`}
          onClick={() =>
            void operar(
              () =>
                acciones.actualizarManguera.mutateAsync({
                  islaId,
                  surtidorId,
                  mangueraId: id,
                  ramalId: manguera.ramalId ?? 0,
                  activo: !activa,
                }),
              `Manguera ${activa ? 'desactivada' : 'activada'}.`,
              avisar,
            )
          }
        >
          {activa ? 'Desactivar' : 'Activar'}
        </Boton>
        <details className="islas-correccion">
          <summary>
            Reasignar el ramal<span className="g-solo-lector"> de {codigo}</span>
          </summary>
          <p className="islas-ayuda">
            Por mantenimiento o reconexión. La manguera conserva su código; si cambia el combustible, cambia su precio.
            Las ventas pasadas no cambian.
          </p>
          <FormularioManguera
            ramales={ramales}
            boton="Reasignar"
            ocupado={ocupado}
            alEnviar={(ramalId) =>
              operar(
                () => acciones.actualizarManguera.mutateAsync({ islaId, surtidorId, mangueraId: id, ramalId, activo: activa }),
                `Manguera reasignada al ramal ${ramalDe(ramalId)}.`,
                avisar,
              )
            }
          />
          <BotonEliminar
            codigo={codigo}
            que={`la manguera ${codigo}`}
            deshabilitado={ocupado}
            eliminar={() =>
              acciones.eliminarManguera
                .mutateAsync({ islaId, surtidorId, mangueraId: id })
                .then(() => avisar({ tipo: 'ok', texto: 'Manguera eliminada.' }))
            }
          />
        </details>
      </div>
    );
  }

  return (
    <div className="islas-surtidor">
      <div className="islas-fila">
        <strong>Surtidor {nombre}</strong>
        <Pastilla tono={activo ? 'verde' : 'gris'}>{activo ? 'Activo' : 'Inactivo'}</Pastilla>
        {esAdmin && (
          <Boton
            variante={activo ? 'peligro' : 'secundario'}
            disabled={ocupado}
            aria-label={`${activo ? 'Desactivar' : 'Activar'} surtidor ${nombre}`}
            onClick={() =>
              void operar(
                () => acciones.actualizarSurtidor.mutateAsync({ islaId, surtidorId, activo: !activo }),
                `Surtidor ${activo ? 'desactivado' : 'activado'}.`,
                avisar,
              )
            }
          >
            {activo ? 'Desactivar' : 'Activar'}
          </Boton>
        )}
      </div>
      {esAdmin && surtidor.numero !== 1 && (
        <details className="islas-correccion">
          <summary>
            Eliminar el surtidor<span className="g-solo-lector"> {nombre}</span>{' '}
            <span className="islas-ayuda">(solo el último de la isla, sin mangueras y en la primera hora)</span>
          </summary>
          <BotonEliminar
            codigo={nombre}
            que={`el surtidor ${nombre}`}
            deshabilitado={ocupado}
            eliminar={() =>
              acciones.eliminarSurtidor.mutateAsync({ islaId, surtidorId }).then(() => avisar({ tipo: 'ok', texto: 'Surtidor eliminado.' }))
            }
          />
        </details>
      )}
      <Tabla
        nombre={`Mangueras del surtidor ${nombre}`}
        filas={posiciones(isla, surtidor)}
        clave={(p) => p.codigo}
        columnas={columnas}
      />
      {esAdmin &&
        (mangueras.length >= MANGUERAS_POR_SURTIDOR ? (
          <p className="islas-ayuda">El surtidor {nombre} tiene sus 6 mangueras.</p>
        ) : (
          <details className="islas-correccion">
            <summary>
              Agregar manguera<span className="g-solo-lector"> al surtidor {nombre}</span>
            </summary>
            <FormularioManguera
              ramales={ramales}
              boton="Agregar manguera"
              ocupado={ocupado}
              alEnviar={(ramalId) =>
                operar(
                  () => acciones.agregarManguera.mutateAsync({ islaId, surtidorId, ramalId }),
                  `Manguera agregada con el ramal ${ramalDe(ramalId)}.`,
                  avisar,
                )
              }
            />
          </details>
        ))}
    </div>
  );
}

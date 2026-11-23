import { Boton, Campo, Pastilla } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import { BotonEliminar } from '../../componentes/BotonEliminar';
import { operar } from '../../componentes/Aviso';
import { useCampoEditable } from '../../componentes/useCampoEditable';
import type { Isla } from '../../consultas/useIslas';
import type { Operaciones } from './operaciones';
import { Surtidor } from './Surtidor';

const CODIGO_VALIDO = /^[A-Za-z0-9-]+$/;

type TarjetaDeIslaProps = { isla: Isla; esAdmin: boolean; operaciones: Operaciones };

export function TarjetaDeIsla({ isla, esAdmin, operaciones }: TarjetaDeIslaProps) {
  const { acciones, avisar, ocupado } = operaciones;
  const id = isla.id ?? 0;
  const codigo = isla.codigo ?? '';
  const activa = isla.activo === true;
  const surtidores = isla.surtidores ?? [];
  const siguiente = Math.max(0, ...surtidores.map((s) => s.numero ?? 0)) + 1;
  const titulo = `isla-${id}-titulo`;

  return (
    <section aria-labelledby={titulo} className="g-tarjeta islas-isla">
      <div className="islas-fila">
        <h2 id={titulo} className="g-tarjeta__titulo">
          {codigo} · {isla.nombre}
        </h2>
        <Pastilla tono={activa ? 'verde' : 'gris'}>{activa ? 'Activa' : 'Inactiva'}</Pastilla>
        {esAdmin && (
          <Boton
            variante={activa ? 'peligro' : 'secundario'}
            disabled={ocupado}
            aria-label={`${activa ? 'Desactivar' : 'Activar'} isla ${codigo}`}
            onClick={() =>
              void operar(
                () => acciones.actualizarIsla.mutateAsync({ id, nombre: isla.nombre ?? '', activo: !activa }),
                `Isla ${codigo} ${activa ? 'desactivada' : 'activada'}.`,
                avisar,
              )
            }
          >
            {activa ? 'Desactivar' : 'Activar'}
          </Boton>
        )}
      </div>
      {esAdmin && (
        <details className="islas-correccion">
          <summary>
            Corregir o eliminar<span className="g-solo-lector"> {codigo}</span>{' '}
            <span className="islas-ayuda">(solo en la primera hora y sin movimientos)</span>
          </summary>
          <CorreccionDeIsla isla={isla} operaciones={operaciones} />
          <BotonEliminar
            codigo={codigo}
            que={`la isla ${codigo}`}
            deshabilitado={ocupado}
            eliminar={() => acciones.eliminarIsla.mutateAsync(id).then(() => avisar({ tipo: 'ok', texto: 'Isla eliminada.' }))}
          />
        </details>
      )}
      {surtidores.length === 0 && <p className="islas-ayuda">Esta isla aún no tiene surtidores.</p>}
      {surtidores.map((surtidor) => (
        <Surtidor key={surtidor.id} isla={isla} surtidor={surtidor} esAdmin={esAdmin} operaciones={operaciones} />
      ))}
      {esAdmin && (
        <div className="islas-fila islas-fila--pie">
          <p className="islas-ayuda">Un surtidor nuevo reserva 6 números de manguera de la isla.</p>
          <Boton
            disabled={ocupado}
            aria-label={`Agregar surtidor S${siguiente} a la isla ${codigo}`}
            onClick={() =>
              void operar(
                () => acciones.agregarSurtidor.mutateAsync(id),
                (actualizada) => {
                  const ultimo = actualizada.surtidores?.at(-1)?.codigo;
                  return ultimo == null ? 'Surtidor agregado.' : `Surtidor ${ultimo} agregado.`;
                },
                avisar,
              )
            }
          >
            Agregar surtidor S{siguiente}
          </Boton>
        </div>
      )}
    </section>
  );
}

/** Corregir el nombre de una isla recién registrada y, si aún no tiene número, su código (la API no cambia el de una numerada). */
function CorreccionDeIsla({ isla, operaciones }: { isla: Isla; operaciones: Operaciones }) {
  const { acciones, avisar, ocupado } = operaciones;
  const corrigeCodigo = isla.numero == null;
  const [codigo, setCodigo] = useCampoEditable(isla.codigo ?? '');
  const [nombre, setNombre] = useCampoEditable(isla.nombre ?? '');
  const [errores, setErrores] = useState<{ codigo?: string; nombre?: string }>({});

  function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (ocupado) return;
    const codigoActual = isla.codigo ?? '';
    const nuevoCodigo = codigo.trim();
    const nuevoNombre = nombre.trim();
    const encontrados = {
      ...(corrigeCodigo && !CODIGO_VALIDO.test(nuevoCodigo) && { codigo: 'Solo letras, números y guion.' }),
      ...(nuevoNombre === '' && { nombre: 'El nombre es obligatorio' }),
    };
    setErrores(encontrados);
    if (Object.keys(encontrados).length > 0) return;
    void operar(
      () =>
        acciones.actualizarIsla.mutateAsync({
          id: isla.id ?? 0,
          nombre: nuevoNombre,
          activo: isla.activo === true,
          ...(corrigeCodigo && nuevoCodigo !== isla.codigo && { codigo: nuevoCodigo }),
        }),
      `Isla ${(corrigeCodigo ? nuevoCodigo : codigoActual).toUpperCase()} corregida.`,
      avisar,
    );
  }

  return (
    <form className="islas-correccion__form" noValidate onSubmit={enviar}>
      {corrigeCodigo && (
        <Campo etiqueta="Código" {...(errores.codigo !== undefined && { error: errores.codigo })}>
          <input name="codigo" maxLength={10} autoComplete="off" autoCapitalize="none" spellCheck={false} value={codigo} onChange={(e) => setCodigo(e.target.value)} />
        </Campo>
      )}
      <Campo etiqueta="Nombre" {...(errores.nombre !== undefined && { error: errores.nombre })}>
        <input name="nombre" maxLength={50} autoComplete="off" value={nombre} onChange={(e) => setNombre(e.target.value)} />
      </Campo>
      <Boton type="submit" disabled={ocupado}>
        Guardar corrección
      </Boton>
    </form>
  );
}

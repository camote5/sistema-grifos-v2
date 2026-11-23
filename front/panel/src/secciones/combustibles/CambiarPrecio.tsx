import { Boton, Campo, Dialogo, formatoSoles } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import { mensajeDeError } from '../../componentes/Aviso';
import { decimal, simboloDeUnidad } from '../../componentes/texto';
import { useAccionesDeProductos } from '../../consultas/useProductos';
import type { Producto } from '../../consultas/useProductos';
import { precioComoTexto, validarPrecio } from './precio';

type CambiarPrecioProps = {
  producto: Producto;
  /** El mensaje de éxito, armado con la respuesta de la API: «Gasohol 90: nuevo precio S/ 16.90 por gal.». */
  alCambiar: (mensaje: string) => void;
};

/** «Cambiar precio» (ADMIN y DUEÑO): un `Dialogo` con el precio nuevo; se valida y viaja como texto. */
export function CambiarPrecio({ producto, alCambiar }: CambiarPrecioProps) {
  const [abierto, setAbierto] = useState(false);
  return (
    <>
      <Boton variante="primario" onClick={() => setAbierto(true)}>
        Cambiar precio
      </Boton>
      <Dialogo abierto={abierto} titulo={`Cambiar precio de ${producto.nombre}`} onCerrar={() => setAbierto(false)}>
        {/* Montado solo abierto: cada apertura parte de un formulario limpio (sin el precio ni el error anterior). */}
        {abierto && <FormularioDePrecio producto={producto} alCambiar={alCambiar} alCerrar={() => setAbierto(false)} />}
      </Dialogo>
    </>
  );
}

function FormularioDePrecio({ producto, alCambiar, alCerrar }: CambiarPrecioProps & { alCerrar: () => void }) {
  const { cambiarPrecio } = useAccionesDeProductos();
  const [precio, setPrecio] = useState('');
  const [error, setError] = useState<string | undefined>();
  const [errorDeApi, setErrorDeApi] = useState<string | undefined>();

  async function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (cambiarPrecio.isPending) return;
    setErrorDeApi(undefined);
    const mensaje = validarPrecio(precio);
    setError(mensaje ?? undefined);
    if (mensaje !== null) return;
    try {
      const actualizado = await cambiarPrecio.mutateAsync({ id: producto.id ?? 0, precio: precioComoTexto(precio) });
      const vigente = decimal(actualizado.precioVigente);
      alCambiar(
        `${actualizado.nombre ?? producto.nombre}: nuevo precio ${vigente === null ? '' : `${formatoSoles(vigente)} `}por ${simboloDeUnidad(actualizado.unidad ?? producto.unidad)}.`,
      );
      alCerrar();
    } catch (fallo) {
      setErrorDeApi(mensajeDeError(fallo, 'No se pudo cambiar el precio; inténtalo de nuevo'));
    }
  }

  return (
    <form className="combustibles-precio" noValidate onSubmit={(e) => void enviar(e)}>
      <p>El precio anterior queda en el historial. Las ventas ya hechas no cambian.</p>
      <Campo etiqueta="Nuevo precio (S/)" {...(error !== undefined && { error })}>
        <input
          name="precio"
          inputMode="decimal"
          autoComplete="off"
          value={precio}
          onChange={(e) => {
            setPrecio(e.target.value);
            setError(undefined);
          }}
        />
      </Campo>
      {errorDeApi !== undefined && (
        <p role="alert" className="g-campo__error">
          {errorDeApi}
        </p>
      )}
      <Boton type="submit" variante="primario" disabled={cambiarPrecio.isPending}>
        Guardar precio
      </Boton>
    </form>
  );
}

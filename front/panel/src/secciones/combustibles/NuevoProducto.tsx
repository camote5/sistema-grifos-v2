import { ErrorDeApi } from '@grifo/compartido/api';
import { useSesion } from '@grifo/compartido/sesion';
import { Boton, Campo } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import { Link, useNavigate } from 'react-router';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { mensajeDeError } from '../../componentes/Aviso';
import { useCatalogoDeCombustibles } from '../../consultas/useCatalogoDeCombustibles';
import { useAccionesDeProductos } from '../../consultas/useProductos';
import { ElegirCombustible, hayPorHabilitar } from './ElegirCombustible';
import { precioComoTexto, validarPrecio } from './precio';
import './combustibles.css';

const CODIGO_VALIDO = /^[A-Za-z0-9-]+$/;

type Errores = Partial<Record<'codigo' | 'nombre' | 'precio' | 'combustible', string | undefined>>;

export function NuevoProducto() {
  const { estado } = useSesion();
  const esAdmin = estado.tipo === 'activa' && estado.usuario.rol === 'ADMIN';
  const navegar = useNavigate();
  const { crear } = useAccionesDeProductos();
  const catalogo = useCatalogoDeCombustibles();
  const [codigo, setCodigo] = useState('');
  const [nombre, setNombre] = useState('');
  const [tipo, setTipo] = useState('COMBUSTIBLE');
  const [unidad, setUnidad] = useState('GAL');
  const [precio, setPrecio] = useState('');
  const [clave, setClave] = useState('');
  const [errores, setErrores] = useState<Errores>({});
  const [errorDeApi, setErrorDeApi] = useState<string | undefined>();

  if (!esAdmin) {
    return (
      <div className="combustibles">
        <CabeceraDePagina titulo="Nuevo producto" />
        <section className="g-tarjeta combustibles-vacio">
          <p>Solo el administrador puede registrar productos.</p>
          <Link className="g-boton g-boton--secundario combustibles-enlace" to="/combustibles">
            Volver a los productos
          </Link>
        </section>
      </div>
    );
  }

  const esCombustible = tipo === 'COMBUSTIBLE';

  async function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (crear.isPending) return;
    setErrorDeApi(undefined);
    const encontrados: Errores = esCombustible
      ? { combustible: clave === '' ? 'Elige el combustible del catálogo' : undefined }
      : {
          codigo: CODIGO_VALIDO.test(codigo.trim()) ? undefined : 'Solo letras, números y guion.',
          nombre: nombre.trim() === '' ? 'El nombre es obligatorio' : undefined,
          precio: precio.trim() === '' ? undefined : (validarPrecio(precio) ?? undefined),
        };
    setErrores(encontrados);
    if (Object.values(encontrados).some((mensaje) => mensaje !== undefined)) return;
    try {
      const creado = await crear.mutateAsync(
        esCombustible
          ? { tipo, combustible: clave }
          : {
              codigo: codigo.trim(),
              nombre: nombre.trim(),
              tipo,
              unidad,
              ...(precio.trim() !== '' && { precio: precioComoTexto(precio) }),
            },
      );
      navegar(`/combustibles/${creado.id}`, { state: { aviso: `Producto ${creado.codigo ?? codigo.trim()} registrado.` } });
    } catch (fallo) {
      const delCampo = fallo instanceof ErrorDeApi ? fallo.errores['combustible'] : undefined;
      if (esCombustible && delCampo !== undefined) setErrores({ combustible: delCampo });
      else setErrorDeApi(mensajeDeError(fallo, 'No se pudo registrar el producto; inténtalo de nuevo'));
    }
  }

  const limpiar = (campo: keyof Errores) => setErrores((previos) => ({ ...previos, [campo]: undefined }));

  return (
    <div className="combustibles">
      <CabeceraDePagina titulo="Nuevo producto" />
      <form className="g-tarjeta combustibles-formulario" aria-label="Nuevo producto" noValidate onSubmit={(e) => void enviar(e)}>
        <div className="combustibles-campos">
          <Campo etiqueta="Tipo">
            <select
              name="tipo"
              value={tipo}
              onChange={(e) => {
                setTipo(e.target.value);
                setErrores({});
              }}
            >
              <option value="COMBUSTIBLE">Combustible</option>
              <option value="TIENDA">Tienda</option>
            </select>
          </Campo>
          {esCombustible ? (
            <ElegirCombustible
              catalogo={catalogo}
              clave={clave}
              onElegir={(elegida) => {
                setClave(elegida);
                limpiar('combustible');
              }}
              error={errores.combustible}
            />
          ) : (
            <>
              <Campo etiqueta="Código" {...(errores.codigo !== undefined && { error: errores.codigo })}>
                <input
                  name="codigo"
                  maxLength={20}
                  autoComplete="off"
                  autoCapitalize="none"
                  spellCheck={false}
                  value={codigo}
                  onChange={(e) => {
                    setCodigo(e.target.value);
                    limpiar('codigo');
                  }}
                />
              </Campo>
              <Campo etiqueta="Nombre" {...(errores.nombre !== undefined && { error: errores.nombre })}>
                <input
                  name="nombre"
                  maxLength={80}
                  autoComplete="off"
                  value={nombre}
                  onChange={(e) => {
                    setNombre(e.target.value);
                    limpiar('nombre');
                  }}
                />
              </Campo>
              <Campo etiqueta="Unidad">
                <select name="unidad" value={unidad} onChange={(e) => setUnidad(e.target.value)}>
                  <option value="GAL">Galón (gal)</option>
                  <option value="L">Litro (L)</option>
                  <option value="M3">Metro cúbico (m³)</option>
                  <option value="UND">Unidad (und)</option>
                </select>
              </Campo>
              <Campo
                etiqueta="Precio inicial (S/)"
                ayuda="Opcional; se puede fijar después."
                {...(errores.precio !== undefined && { error: errores.precio })}
              >
                <input
                  name="precio"
                  inputMode="decimal"
                  autoComplete="off"
                  value={precio}
                  onChange={(e) => {
                    setPrecio(e.target.value);
                    limpiar('precio');
                  }}
                />
              </Campo>
            </>
          )}
        </div>
        <p className="combustibles-ayuda">
          {esCombustible
            ? 'El nombre, el código y la unidad salen del catálogo y no se pueden cambiar. El precio se fija después.'
            : 'El código, el tipo y la unidad no se pueden cambiar después, porque las ventas dependen de ellos.'}
        </p>
        {errorDeApi !== undefined && (
          <p role="alert" className="g-campo__error">
            {errorDeApi}
          </p>
        )}
        <div className="combustibles-botones">
          <Boton type="submit" variante="primario" disabled={crear.isPending || (esCombustible && !hayPorHabilitar(catalogo))}>
            Registrar producto
          </Boton>
          <Link className="g-boton g-boton--secundario combustibles-enlace" to="/combustibles">
            Volver a los productos
          </Link>
        </div>
      </form>
    </div>
  );
}

import { useSesion } from '@grifo/compartido/sesion';
import { Boton, Campo } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import { Link, useNavigate } from 'react-router';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { mensajeDeError } from '../../componentes/Aviso';
import { useAccionesDeProductos } from '../../consultas/useProductos';
import { precioComoTexto, validarPrecio } from './precio';
import './combustibles.css';

const CODIGO_VALIDO = /^[A-Za-z0-9-]+$/;

type Errores = Partial<Record<'codigo' | 'nombre' | 'precio' | 'letra', string | undefined>>;

export function NuevoProducto() {
  const { estado } = useSesion();
  const esAdmin = estado.tipo === 'activa' && estado.usuario.rol === 'ADMIN';
  const navegar = useNavigate();
  const { crear } = useAccionesDeProductos();
  const [codigo, setCodigo] = useState('');
  const [nombre, setNombre] = useState('');
  const [tipo, setTipo] = useState('COMBUSTIBLE');
  const [unidad, setUnidad] = useState('GAL');
  const [precio, setPrecio] = useState('');
  const [letra, setLetra] = useState('');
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
    const letraLimpia = letra.trim().toUpperCase();
    const encontrados: Errores = {
      codigo: CODIGO_VALIDO.test(codigo.trim()) ? undefined : 'Solo letras, números y guion.',
      nombre: nombre.trim() === '' ? 'El nombre es obligatorio' : undefined,
      precio: precio.trim() === '' ? undefined : (validarPrecio(precio) ?? undefined),
      letra:
        !esCombustible || /^[A-Z]$/.test(letraLimpia)
          ? undefined
          : letraLimpia === ''
            ? 'Un combustible necesita su letra de ramal.'
            : 'Una sola letra, de la A a la Z.',
    };
    setErrores(encontrados);
    if (Object.values(encontrados).some((mensaje) => mensaje !== undefined)) return;
    try {
      const creado = await crear.mutateAsync({
        codigo: codigo.trim(),
        nombre: nombre.trim(),
        tipo,
        unidad,
        ...(precio.trim() !== '' && { precio: precioComoTexto(precio) }),
        ...(esCombustible && { letraRamal: letraLimpia }),
      });
      navegar(`/combustibles/${creado.id}`, { state: { aviso: `Producto ${creado.codigo ?? codigo.trim()} registrado.` } });
    } catch (fallo) {
      setErrorDeApi(mensajeDeError(fallo, 'No se pudo registrar el producto; inténtalo de nuevo'));
    }
  }

  const limpiar = (campo: keyof Errores) => setErrores((previos) => ({ ...previos, [campo]: undefined }));

  return (
    <div className="combustibles">
      <CabeceraDePagina titulo="Nuevo producto" />
      <form className="g-tarjeta combustibles-formulario" aria-label="Nuevo producto" noValidate onSubmit={(e) => void enviar(e)}>
        <div className="combustibles-campos">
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
          <Campo etiqueta="Tipo">
            <select name="tipo" value={tipo} onChange={(e) => setTipo(e.target.value)}>
              <option value="COMBUSTIBLE">Combustible</option>
              <option value="TIENDA">Tienda</option>
            </select>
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
          {esCombustible && (
            <Campo
              etiqueta="Letra de ramal"
              ayuda="Solo combustibles: P para Premium da los ramales P-R-1, P-R-2…"
              {...(errores.letra !== undefined && { error: errores.letra })}
            >
              <input
                name="letraRamal"
                maxLength={1}
                autoComplete="off"
                autoCapitalize="characters"
                spellCheck={false}
                value={letra}
                onChange={(e) => {
                  setLetra(e.target.value);
                  limpiar('letra');
                }}
              />
            </Campo>
          )}
        </div>
        <p className="combustibles-ayuda">
          El código, el tipo y la unidad no se pueden cambiar después, porque las ventas dependen de ellos.
        </p>
        {errorDeApi !== undefined && (
          <p role="alert" className="g-campo__error">
            {errorDeApi}
          </p>
        )}
        <div className="combustibles-botones">
          <Boton type="submit" variante="primario" disabled={crear.isPending}>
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

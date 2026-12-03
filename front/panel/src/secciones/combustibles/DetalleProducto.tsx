import { ErrorDeApi } from '@grifo/compartido/api';
import { useSesion } from '@grifo/compartido/sesion';
import { Boton, Campo, Pastilla, Tabla, formatoFechaHora, formatoSoles } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { ZonaDeAviso, mensajeDeError, operar, useAvisoDeNavegacion } from '../../componentes/Aviso';
import type { Aviso } from '../../componentes/Aviso';
import { BotonEliminar } from '../../componentes/BotonEliminar';
import { Dinero } from '../../componentes/Dinero';
import { decimal, etiqueta, simboloDeUnidad } from '../../componentes/texto';
import { useCampoEditable } from '../../componentes/useCampoEditable';
import { useCatalogoDeCombustibles } from '../../consultas/useCatalogoDeCombustibles';
import { useAccionesDeProductos, usePrecios, usePreciosPorEstacion, useProducto } from '../../consultas/useProductos';
import type { Producto } from '../../consultas/useProductos';
import { CambiarPrecio } from './CambiarPrecio';
import { ElegirCombustible, hayPorHabilitar } from './ElegirCombustible';
import { PrecioPorEstacion } from './PrecioPorEstacion';
import './combustibles.css';

const CODIGO_VALIDO = /^[A-Za-z0-9-]+$/;

function Volver() {
  return (
    <Link className="g-boton g-boton--secundario combustibles-enlace" to="/combustibles">
      Volver a los productos
    </Link>
  );
}

export function DetalleProducto() {
  const id = Number(useParams()['id']);
  return Number.isInteger(id) && id > 0 ? <PaginaDelProducto id={id} /> : <NoEncontrado />;
}

function NoEncontrado() {
  return (
    <div className="combustibles">
      <CabeceraDePagina titulo="Producto" />
      <section className="g-tarjeta combustibles-vacio">
        <p>No encontramos ese producto</p>
        <Volver />
      </section>
    </div>
  );
}

/** Un producto de tienda registrado hace menos de una hora: se puede corregir código, nombre y unidad (la API decide). Un combustible sale del catálogo. */
function esReciente(producto: Producto): boolean {
  return producto.tipo !== 'COMBUSTIBLE' && producto.creadoEn != null && Date.now() - new Date(producto.creadoEn).getTime() < 60 * 60 * 1000;
}

function PaginaDelProducto({ id }: { id: number }) {
  const consulta = useProducto(id);
  // El aviso con el que se llegó (tras registrar) y los de esta página (precio, datos) comparten la zona.
  const [aviso, setAviso] = useAvisoDeNavegacion();
  const producto = consulta.data;

  if (producto === undefined) {
    if (consulta.error instanceof ErrorDeApi && consulta.error.estado === 404) return <NoEncontrado />;
    return (
      <div className="combustibles">
        <CabeceraDePagina titulo="Producto" />
        {consulta.isError ? (
          <div role="alert" className="panel-error">
            <p>{mensajeDeError(consulta.error, 'No se pudo cargar el producto')}</p>
            <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
            <Volver />
          </div>
        ) : (
          <p aria-busy="true">Cargando…</p>
        )}
      </div>
    );
  }
  return <Detalle producto={producto} aviso={aviso} avisar={setAviso} />;
}

function Detalle({ producto, aviso, avisar }: { producto: Producto; aviso: Aviso | undefined; avisar: (aviso: Aviso) => void }) {
  const { estado } = useSesion();
  const esAdmin = estado.tipo === 'activa' && estado.usuario.rol === 'ADMIN';
  // Cambiar un precio es una decisión del dueño (03/12/26): al administrador la API le responde 403.
  const esDueno = estado.tipo === 'activa' && estado.usuario.rol === 'DUENO';
  const navegar = useNavigate();
  const acciones = useAccionesDeProductos();
  const precios = usePrecios(producto.id ?? 0);
  const vigente = decimal(producto.precioVigente);
  // Si todas las estaciones cobran su precio propio (una sede, o todas con el de ms-precios), el cambio manual no
  // tendría efecto: toca el precio de la empresa, que nadie cobra. Comparte la consulta con «Precio por estación».
  const porEstacion = usePreciosPorEstacion(producto.id ?? 0);
  const soloPreciosPropios = (porEstacion.data?.length ?? 0) > 0 && porEstacion.data!.every((p) => p.origen === 'ESTACION');
  const unidad = simboloDeUnidad(producto.unidad);

  return (
    <div className="combustibles">
      <CabeceraDePagina titulo={`${producto.codigo} · ${producto.nombre}`}>
        <Pastilla tono={producto.activo ? 'verde' : 'gris'}>{producto.activo ? 'Activo' : 'Inactivo'}</Pastilla>
      </CabeceraDePagina>
      <ZonaDeAviso aviso={aviso} />

      <div className="combustibles-columnas">
        <section aria-labelledby="producto-precio" className="g-tarjeta combustibles-tarjeta">
          <h2 id="producto-precio" className="g-tarjeta__titulo">
            Precio vigente
          </h2>
          {vigente === null ? (
            <p>Todavía no tiene precio.</p>
          ) : (
            <p className="combustibles-precio-vigente">
              {formatoSoles(vigente)} <span className="combustibles-ayuda">por {unidad}</span>
            </p>
          )}
          {soloPreciosPropios ? (
            <p className="combustibles-ayuda">Lo publica el centro: no se cambia desde aquí.</p>
          ) : esDueno ? (
            <div>
              <CambiarPrecio producto={producto} alCambiar={(texto) => avisar({ tipo: 'ok', texto })} />
            </div>
          ) : (
            <p className="combustibles-ayuda">El precio lo cambia el dueño.</p>
          )}
        </section>

        {esAdmin && (
          <section aria-labelledby="producto-datos" className="g-tarjeta combustibles-tarjeta">
            <h2 id="producto-datos" className="g-tarjeta__titulo">
              Datos del producto
            </h2>
            {producto.tipo === 'COMBUSTIBLE' && producto.combustible == null && (
              <EnlazarConElCatalogo producto={producto} avisar={avisar} />
            )}
            <DatosDelProducto producto={producto} avisar={avisar} />
            <BotonEliminar
              codigo={producto.codigo ?? ''}
              que={`el producto ${producto.codigo}`}
              eliminar={() =>
                acciones.eliminar
                  .mutateAsync(producto.id ?? 0)
                  .then(() => navegar('/combustibles', { state: { aviso: 'Producto eliminado.' } }))
              }
            />
          </section>
        )}
      </div>

      <PrecioPorEstacion productoId={producto.id ?? 0} />

      <section aria-labelledby="producto-historial" className="g-tarjeta combustibles-tarjeta">
        <h2 id="producto-historial" className="g-tarjeta__titulo">
          Historial de precios
        </h2>
        <p className="combustibles-ayuda">El precio vigente y los anteriores. El de cada estación está en «Precio por estación».</p>
        {precios.isError ? (
          <div role="alert" className="panel-error">
            <p>{mensajeDeError(precios.error, 'No se pudo cargar el historial de precios')}</p>
            <Boton onClick={() => void precios.refetch()}>Reintentar</Boton>
          </div>
        ) : (
          <Tabla
            nombre="Historial de precios"
            filas={precios.data ?? []}
            clave={(p) => p.vigenteDesde ?? ''}
            vacio={precios.data === undefined ? 'Cargando…' : 'Sin precios registrados.'}
            columnas={[
              { clave: 'precio', titulo: 'Precio', encabezadoDeFila: true, alinear: 'fin', celda: (p) => <Dinero valor={p.precio} /> },
              { clave: 'desde', titulo: 'Desde', celda: (p) => (p.vigenteDesde == null ? '—' : formatoFechaHora(p.vigenteDesde)) },
              { clave: 'hasta', titulo: 'Hasta', celda: (p) => (p.vigenteHasta == null ? '—' : formatoFechaHora(p.vigenteHasta)) },
              { clave: 'estado', titulo: 'Estado', celda: (p) => (p.vigente ? <Pastilla tono="verde">Vigente</Pastilla> : '') },
            ]}
          />
        )}
      </section>
      <Volver />
    </div>
  );
}

/** Un combustible creado antes del catálogo: no recibe precios automáticos hasta enlazarlo con una clave. */
function EnlazarConElCatalogo({ producto, avisar }: { producto: Producto; avisar: (aviso: Aviso) => void }) {
  const { actualizar } = useAccionesDeProductos();
  const catalogo = useCatalogoDeCombustibles();
  const [clave, setClave] = useState('');
  const [error, setError] = useState<string | undefined>();

  function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (actualizar.isPending) return;
    if (clave === '') {
      setError('Elige el combustible del catálogo');
      return;
    }
    void operar(
      () => actualizar.mutateAsync({ id: producto.id ?? 0, nombre: producto.nombre ?? '', activo: producto.activo === true, combustible: clave }),
      'Producto enlazado con el catálogo.',
      avisar,
    );
  }

  return (
    <form className="combustibles-datos" aria-label="Enlazar con el catálogo" noValidate onSubmit={enviar}>
      <p role="status">Sin estandarizar: no recibe precios automáticos</p>
      <ElegirCombustible
        catalogo={catalogo}
        clave={clave}
        onElegir={(elegida) => {
          setClave(elegida);
          setError(undefined);
        }}
        error={error}
      />
      <div>
        <Boton type="submit" variante="secundario" disabled={actualizar.isPending || !hayPorHabilitar(catalogo)}>
          Enlazar con el catálogo
        </Boton>
      </div>
    </form>
  );
}

/** Solo «Activo» siempre; código, nombre y unidad solo en la primera hora (y la API decide). Solo viaja lo que cambió. */
function DatosDelProducto({ producto, avisar }: { producto: Producto; avisar: (aviso: Aviso) => void }) {
  const { actualizar } = useAccionesDeProductos();
  const reciente = esReciente(producto);
  // Cada campo sigue al producto hasta que se edita (otro administrador puede cambiarlo mientras tanto).
  const [codigo, setCodigo] = useCampoEditable(producto.codigo ?? '');
  const [nombre, setNombre] = useCampoEditable(producto.nombre ?? '');
  const [unidad, setUnidad] = useCampoEditable(producto.unidad ?? 'GAL');
  const [activo, setActivo] = useCampoEditable(producto.activo === true);
  const [errores, setErrores] = useState<{ codigo?: string | undefined; nombre?: string | undefined }>({});

  function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (actualizar.isPending) return;
    const encontrados = {
      codigo: reciente && !CODIGO_VALIDO.test(codigo.trim()) ? 'Solo letras, números y guion.' : undefined,
      nombre: reciente && nombre.trim() === '' ? 'El nombre es obligatorio' : undefined,
    };
    setErrores(encontrados);
    if (encontrados.codigo !== undefined || encontrados.nombre !== undefined) return;
    void operar(
      () =>
        actualizar.mutateAsync({
          id: producto.id ?? 0,
          nombre: reciente ? nombre.trim() : (producto.nombre ?? ''),
          activo,
          ...(reciente && codigo.trim() !== producto.codigo && { codigo: codigo.trim() }),
          ...(reciente && unidad !== producto.unidad && { unidad }),
        }),
      'Producto actualizado.',
      avisar,
    );
  }

  return (
    <form className="combustibles-datos" aria-label="Datos del producto" noValidate onSubmit={enviar}>
      {producto.tipo === 'COMBUSTIBLE' && (
        <dl className="combustibles-catalogo">
          <div>
            <dt>Nombre</dt>
            <dd>{producto.nombre}</dd>
          </div>
          <div>
            <dt>Código</dt>
            <dd>{producto.codigo}</dd>
          </div>
          <div>
            <dt>Unidad</dt>
            <dd>{simboloDeUnidad(producto.unidad)}</dd>
          </div>
        </dl>
      )}
      {reciente && (
        <Campo etiqueta="Código" {...(errores.codigo !== undefined && { error: errores.codigo })}>
          <input
            name="codigo"
            maxLength={20}
            autoComplete="off"
            autoCapitalize="none"
            spellCheck={false}
            value={codigo}
            onChange={(e) => setCodigo(e.target.value)}
          />
        </Campo>
      )}
      {reciente && (
        <Campo etiqueta="Nombre" {...(errores.nombre !== undefined && { error: errores.nombre })}>
          <input name="nombre" maxLength={80} autoComplete="off" value={nombre} onChange={(e) => setNombre(e.target.value)} />
        </Campo>
      )}
      {reciente && (
        <Campo etiqueta="Unidad">
          <select name="unidad" value={unidad} onChange={(e) => setUnidad(e.target.value)}>
            <option value="GAL">Galón (gal)</option>
            <option value="L">Litro (L)</option>
            <option value="M3">Metro cúbico (m³)</option>
            <option value="UND">Unidad (und)</option>
          </select>
        </Campo>
      )}
      <label className="combustibles-activo">
        <input type="checkbox" name="activo" checked={activo} onChange={(e) => setActivo(e.target.checked)} />
        Activo
      </label>
      <p className="combustibles-ayuda">
        {reciente
          ? `Tipo: ${etiqueta(producto.tipo)}. Registrado hace menos de una hora: mientras no tenga movimientos se pueden corregir el código, el nombre y la unidad, o eliminarlo.`
          : producto.tipo === 'COMBUSTIBLE'
            ? 'El nombre, el código y la unidad salen del catálogo y no se editan.'
            : `Tipo: ${etiqueta(producto.tipo)} · Unidad: ${simboloDeUnidad(producto.unidad)}. El código, el nombre y la unidad no se editan.`}
      </p>
      <div>
        <Boton type="submit" variante="primario" disabled={actualizar.isPending}>
          Guardar
        </Boton>
      </div>
    </form>
  );
}

import { ErrorDeApi } from '@grifo/compartido/api';
import type { FiltrosProductos } from '@grifo/compartido/api';
import { useSesion } from '@grifo/compartido/sesion';
import { Boton, Campo, Pastilla, Tabla } from '@grifo/compartido/ui';
import { useState } from 'react';
import { Link, useLocation, useSearchParams } from 'react-router';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { ZonaDeAviso, avisoDeNavegacion } from '../../componentes/Aviso';
import { Dinero } from '../../componentes/Dinero';
import { etiqueta, simboloDeUnidad } from '../../componentes/texto';
import { useProductos } from '../../consultas/useProductos';
import './combustibles.css';

const TIPOS: ReadonlyArray<NonNullable<FiltrosProductos['tipo']>> = ['COMBUSTIBLE', 'TIENDA'];

function leerTipo(parametros: URLSearchParams): FiltrosProductos['tipo'] {
  return TIPOS.find((tipo) => tipo === parametros.get('tipo'));
}

export function Combustibles() {
  const { estado } = useSesion();
  const esAdmin = estado.tipo === 'activa' && estado.usuario.rol === 'ADMIN';
  const [parametros, fijarParametros] = useSearchParams();
  const tipo = leerTipo(parametros);
  const consulta = useProductos({ ...(tipo !== undefined && { tipo }) });
  const { state } = useLocation();

  return (
    <div className="combustibles">
      <CabeceraDePagina titulo="Combustibles y precios">
        {esAdmin && (
          <Link className="g-boton g-boton--primario combustibles-enlace" to="/combustibles/nuevo">
            Nuevo producto
          </Link>
        )}
      </CabeceraDePagina>
      <ZonaDeAviso aviso={avisoDeNavegacion(state)} />
      <FiltroDeTipo
        tipo={tipo}
        alFiltrar={(nuevo) =>
          fijarParametros((previos) => {
            const siguientes = new URLSearchParams(previos);
            if (nuevo === undefined) siguientes.delete('tipo');
            else siguientes.set('tipo', nuevo);
            return siguientes;
          })
        }
      />
      {consulta.isError && (
        <div role="alert" className="panel-error">
          <p>{consulta.error instanceof ErrorDeApi ? consulta.error.detalle : 'No se pudieron cargar los productos'}</p>
          <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
        </div>
      )}
      <section aria-label="Lista de productos" className="g-tarjeta combustibles-lista">
        {consulta.data === undefined ? (
          !consulta.isError && <p aria-busy="true">Cargando…</p>
        ) : (
          <Tabla
            nombre="Productos"
            filas={consulta.data}
            clave={(p) => p.id ?? 0}
            vacio={tipo === undefined ? 'No hay productos.' : 'No hay productos de este tipo.'}
            columnas={[
              {
                clave: 'codigo',
                titulo: 'Código',
                encabezadoDeFila: true,
                celda: (p) => (
                  <Link className="combustibles-codigo" to={`/combustibles/${p.id}`}>
                    {p.codigo}
                  </Link>
                ),
              },
              { clave: 'nombre', titulo: 'Nombre', celda: (p) => p.nombre },
              { clave: 'tipo', titulo: 'Tipo', celda: (p) => etiqueta(p.tipo) },
              { clave: 'unidad', titulo: 'Unidad', celda: (p) => simboloDeUnidad(p.unidad) },
              {
                clave: 'precio',
                titulo: 'Precio vigente',
                alinear: 'fin',
                celda: (p) => (p.precioVigente === undefined ? <span>Sin precio</span> : <Dinero valor={p.precioVigente} />),
              },
              {
                clave: 'estado',
                titulo: 'Estado',
                celda: (p) => <Pastilla tono={p.activo ? 'verde' : 'gris'}>{p.activo ? 'Activo' : 'Inactivo'}</Pastilla>,
              },
            ]}
          />
        )}
      </section>
    </div>
  );
}

/** Tipo del listado: se aplica con «Filtrar» (como los filtros de Comprobantes y Cajas) y vive en la URL. */
function FiltroDeTipo({ tipo, alFiltrar }: { tipo: FiltrosProductos['tipo']; alFiltrar: (tipo: FiltrosProductos['tipo']) => void }) {
  const [borrador, setBorrador] = useState(tipo ?? '');
  const [deUrl, setDeUrl] = useState(tipo);
  if (deUrl !== tipo) {
    setDeUrl(tipo);
    setBorrador(tipo ?? '');
  }
  return (
    <search>
      <form
        className="g-tarjeta combustibles-filtro"
        aria-label="Filtro de productos"
        method="get"
        onSubmit={(evento) => {
          evento.preventDefault();
          alFiltrar(TIPOS.find((t) => t === borrador));
        }}
      >
        <Campo etiqueta="Tipo">
          <select name="tipo" value={borrador} onChange={(e) => setBorrador(e.target.value)}>
            <option value="">Todos</option>
            <option value="COMBUSTIBLE">Combustible</option>
            <option value="TIENDA">Tienda</option>
          </select>
        </Campo>
        <Boton type="submit" variante="primario">
          Filtrar
        </Boton>
      </form>
    </search>
  );
}

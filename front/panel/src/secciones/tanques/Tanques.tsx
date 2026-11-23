import { ErrorDeApi } from '@grifo/compartido/api';
import { useSesion } from '@grifo/compartido/sesion';
import { Boton, Pastilla, Tabla, formatoVolumen } from '@grifo/compartido/ui';
import { Link, useLocation } from 'react-router';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { ZonaDeAviso } from '../../componentes/Aviso';
import { SelectorDeEstacion } from '../../componentes/SelectorDeEstacion';
import { SIN_DATO, decimal } from '../../componentes/texto';
import { useEstacionElegida } from '../../consultas/useEstacionElegida';
import { useTanques } from '../../consultas/useTanques';
import type { Tanque } from '../../consultas/useTanques';
import './tanques.css';

/** El aviso con el que se llegó (tras guardar o eliminar en el formulario); solo se acepta texto. */
function avisoDeNavegacion(estado: unknown): string | undefined {
  const aviso = typeof estado === 'object' && estado !== null ? (estado as { aviso?: unknown }).aviso : undefined;
  return typeof aviso === 'string' ? aviso : undefined;
}

function Volumen({ valor, tanque }: { valor: number | undefined; tanque: Tanque }) {
  const texto = decimal(valor);
  return <span>{texto === null ? SIN_DATO : formatoVolumen(texto, tanque.unidad ?? 'GAL')}</span>;
}

export function Tanques() {
  const { estado } = useSesion();
  const esAdmin = estado.tipo === 'activa' && estado.usuario.rol === 'ADMIN';
  const { estacionId, listo } = useEstacionElegida();
  const consulta = useTanques(estacionId, listo);
  const { search, state } = useLocation();
  const aviso = avisoDeNavegacion(state);

  return (
    <div className="tanques">
      <CabeceraDePagina
        titulo="Tanques"
        subtitulo="Cada tanque guarda un solo combustible. Los niveles mínimo y crítico sirven para alertar cuando el stock baja."
      >
        <SelectorDeEstacion />
        {esAdmin && (
          <Link className="g-boton g-boton--primario tanques-nuevo" to={{ pathname: '/tanques/nuevo', search }}>
            Nuevo tanque
          </Link>
        )}
      </CabeceraDePagina>
      <ZonaDeAviso aviso={aviso === undefined ? undefined : { tipo: 'ok', texto: aviso }} />
      {consulta.isError && (
        <div role="alert" className="panel-error">
          <p>{consulta.error instanceof ErrorDeApi ? consulta.error.detalle : 'No se pudieron cargar los tanques'}</p>
          <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
        </div>
      )}
      <section aria-label="Lista de tanques" className="g-tarjeta tanques-lista">
        {consulta.data === undefined ? (
          !consulta.isError && <p aria-busy="true">Cargando…</p>
        ) : (
          <Tabla
            nombre="Tanques"
            filas={consulta.data}
            clave={(t) => t.id ?? 0}
            vacio="Aún no hay tanques registrados."
            columnas={[
              { clave: 'codigo', titulo: 'Código', encabezadoDeFila: true, celda: (t) => t.codigo },
              { clave: 'combustible', titulo: 'Combustible', celda: (t) => t.productoNombre },
              { clave: 'capacidad', titulo: 'Capacidad', alinear: 'fin', celda: (t) => <Volumen valor={t.capacidadGal} tanque={t} /> },
              { clave: 'minimo', titulo: 'Mínimo', alinear: 'fin', celda: (t) => <Volumen valor={t.nivelMinimoGal} tanque={t} /> },
              { clave: 'critico', titulo: 'Crítico', alinear: 'fin', celda: (t) => <Volumen valor={t.nivelCriticoGal} tanque={t} /> },
              {
                clave: 'estado',
                titulo: 'Estado',
                celda: (t) => <Pastilla tono={t.activo ? 'verde' : 'gris'}>{t.activo ? 'Activo' : 'Inactivo'}</Pastilla>,
              },
              ...(esAdmin
                ? [
                    {
                      clave: 'acciones',
                      titulo: 'Acciones',
                      celda: (t: Tanque) => (
                        <Link
                          className="g-boton g-boton--secundario tanques-editar"
                          to={{ pathname: `/tanques/${t.id}`, search }}
                          aria-label={`Editar ${t.codigo}`}
                        >
                          Editar
                        </Link>
                      ),
                    },
                  ]
                : []),
            ]}
          />
        )}
      </section>
    </div>
  );
}

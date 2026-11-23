import { ErrorDeApi } from '@grifo/compartido/api';
import { Boton, Campo } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router';
import { mensajeDeError } from '../../componentes/Aviso';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { erroresDeApi } from '../../componentes/erroresDeApi';
import { PaginaConMensaje, SoloAdmin } from '../../componentes/SoloAdmin';
import { useCampoEditable } from '../../componentes/useCampoEditable';
import { useAccionesDeEstaciones, useEstacion } from '../../consultas/useEstaciones';
import type { EstacionDeLista } from '../../consultas/useEstaciones';
import './estaciones.css';

const VOLVER = { a: '/estaciones', texto: 'Volver a Estaciones' };
type Campos = 'codigo' | 'nombre' | 'direccion' | 'codigoSunat' | 'cantidadIslas';
const CAMPOS: ReadonlyArray<Campos> = ['codigo', 'nombre', 'direccion', 'codigoSunat', 'cantidadIslas'];
type Errores = Partial<Record<Campos, string>>;

const NoEncontrada = () => <PaginaConMensaje titulo="Estación" mensaje="No encontramos esa estación" volver={VOLVER} />;

/** `/estaciones/nueva` registra; `/estaciones/:id` edita. Escribir es solo del administrador. */
export function FormularioEstacion() {
  const { id } = useParams();
  const numero = id === undefined ? undefined : Number(id);
  return (
    <SoloAdmin titulo="Estación" mensaje="Solo el administrador puede registrar o editar estaciones." volver={VOLVER}>
      {numero === undefined ? (
        <Pagina />
      ) : !Number.isInteger(numero) || numero <= 0 ? (
        <NoEncontrada />
      ) : (
        <Editar id={numero} />
      )}
    </SoloAdmin>
  );
}

function Editar({ id }: { id: number }) {
  const consulta = useEstacion(id);
  if (consulta.data === undefined) {
    if (consulta.error instanceof ErrorDeApi && consulta.error.estado === 404) return <NoEncontrada />;
    return (
      <div className="estaciones">
        <CabeceraDePagina titulo="Estación" />
        {consulta.isError ? (
          <div role="alert" className="panel-error">
            <p>{mensajeDeError(consulta.error, 'No se pudo cargar la estación')}</p>
            <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
          </div>
        ) : (
          <p aria-busy="true">Cargando…</p>
        )}
      </div>
    );
  }
  return <Pagina estacion={consulta.data} />;
}

function Pagina({ estacion }: { estacion?: EstacionDeLista }) {
  const navegar = useNavigate();
  const { search } = useLocation();
  const acciones = useAccionesDeEstaciones();
  const [errores, setErrores] = useState<Errores>({});
  const [general, setGeneral] = useState<string | undefined>();
  // Cada campo sigue a los datos de la estación hasta que se edita (otro administrador, un refresco).
  const [codigo, setCodigo] = useCampoEditable('');
  const [nombre, setNombre] = useCampoEditable(estacion?.nombre ?? '');
  const [direccion, setDireccion] = useCampoEditable(estacion?.direccion ?? '');
  const [codigoSunat, setCodigoSunat] = useCampoEditable('');
  const [islas, setIslas] = useCampoEditable('6');
  const [activo, setActivo] = useCampoEditable(estacion?.activo ?? true);
  const pendiente = acciones.crear.isPending || acciones.actualizar.isPending;
  const titulo = estacion === undefined ? 'Nueva estación' : `Editar ${estacion.nombre}`;

  async function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (pendiente) return;
    setGeneral(undefined);
    const cantidad = Number(islas);
    const encontrados: Errores = {
      ...(estacion === undefined && !/^[A-Za-z0-9-]{1,10}$/.test(codigo.trim()) && { codigo: 'Letras, números y guion; hasta 10.' }),
      ...(nombre.trim() === '' && { nombre: 'Escribe el nombre.' }),
      ...(direccion.trim() === '' && { direccion: 'Escribe la dirección.' }),
      ...(estacion === undefined && !/^\d{4}$/.test(codigoSunat.trim()) && { codigoSunat: 'Tiene 4 dígitos.' }),
      ...(estacion === undefined && !(/^\d{1,2}$/.test(islas.trim()) && cantidad >= 1 && cantidad <= 20) && { cantidadIslas: 'Entre 1 y 20 islas.' }),
    };
    setErrores(encontrados);
    if (Object.keys(encontrados).length > 0) return;

    try {
      const guardada =
        estacion === undefined
          ? await acciones.crear.mutateAsync({
              codigo: codigo.trim(),
              nombre: nombre.trim(),
              direccion: direccion.trim(),
              codigoSunat: codigoSunat.trim(),
              cantidadIslas: cantidad,
            })
          : await acciones.actualizar.mutateAsync({ id: estacion.id ?? 0, nombre: nombre.trim(), direccion: direccion.trim(), activo });
      navegar(
        { pathname: '/estaciones', search },
        {
          state: {
            aviso:
              `Estación ${guardada.codigo ?? codigo.trim()} guardada.` +
              (estacion === undefined ? ' Ya tiene sus series de boletas, facturas y notas de crédito.' : ''),
          },
        },
      );
    } catch (fallo) {
      const { campos, general: mensaje } = erroresDeApi(fallo, CAMPOS, 'No se pudo guardar la estación; inténtalo de nuevo');
      setErrores(campos);
      setGeneral(mensaje);
    }
  }

  const alEscribir = (campo: Campos, fijar: (texto: string) => void) => (e: { target: { value: string } }) => {
    fijar(e.target.value);
    setErrores((previos) => ({ ...previos, [campo]: undefined }));
  };
  const error = (campo: Campos) => (errores[campo] === undefined ? {} : { error: errores[campo] });

  return (
    <div className="estaciones">
      <CabeceraDePagina titulo={titulo} />
      <form className="g-tarjeta estaciones-formulario" aria-label={titulo} noValidate onSubmit={(e) => void enviar(e)}>
        <div className="estaciones-campos">
          {estacion === undefined && (
            <Campo etiqueta="Código" {...error('codigo')}>
              <input name="codigo" maxLength={10} autoComplete="off" spellCheck={false} value={codigo} onChange={alEscribir('codigo', setCodigo)} />
            </Campo>
          )}
          <Campo etiqueta="Nombre" {...error('nombre')}>
            <input name="nombre" maxLength={80} autoComplete="off" value={nombre} onChange={alEscribir('nombre', setNombre)} />
          </Campo>
          <Campo etiqueta="Dirección" {...error('direccion')}>
            <input name="direccion" maxLength={200} autoComplete="off" value={direccion} onChange={alEscribir('direccion', setDireccion)} />
          </Campo>
          {estacion === undefined && (
            <>
              <Campo
                etiqueta="Código de establecimiento SUNAT"
                ayuda="El código de anexo; 0000 es el domicilio fiscal."
                {...error('codigoSunat')}
              >
                <input name="codigoSunat" inputMode="numeric" maxLength={4} autoComplete="off" value={codigoSunat} onChange={alEscribir('codigoSunat', setCodigoSunat)} />
              </Campo>
              <Campo
                etiqueta="Cantidad de islas"
                ayuda="Cada isla nace con sus dos terminales numeradas; luego se pueden agregar más."
                {...error('cantidadIslas')}
              >
                <input name="cantidadIslas" inputMode="numeric" autoComplete="off" value={islas} onChange={alEscribir('cantidadIslas', setIslas)} />
              </Campo>
            </>
          )}
          {estacion !== undefined && (
            <label className="estaciones-activo">
              <input type="checkbox" name="activo" checked={activo} onChange={(e) => setActivo(e.target.checked)} />
              Activa
            </label>
          )}
        </div>
        {general !== undefined && (
          <p role="alert" className="g-campo__error">
            {general}
          </p>
        )}
        <div className="estaciones-botones">
          <Boton type="submit" variante="primario" disabled={pendiente}>
            {estacion === undefined ? 'Registrar estación' : 'Guardar'}
          </Boton>
          <Link className="g-boton g-boton--secundario estaciones-enlace" to={{ pathname: '/estaciones', search }}>
            {VOLVER.texto}
          </Link>
        </div>
      </form>
    </div>
  );
}

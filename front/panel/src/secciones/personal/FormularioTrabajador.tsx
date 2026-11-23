import { ErrorDeApi } from '@grifo/compartido/api';
import { Boton, Campo } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import { useNavigate, useParams } from 'react-router';
import { mensajeDeError } from '../../componentes/Aviso';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { PaginaConMensaje, SoloAdmin } from '../../componentes/SoloAdmin';
import { hoyEnLima } from '../../componentes/texto';
import { useCampoEditable } from '../../componentes/useCampoEditable';
import { useAccionesDePersonal, useTrabajador } from '../../consultas/usePersonal';
import type { Trabajador } from '../../consultas/usePersonal';
import { erroresDeApi } from './errores';
import { VolverAPersonal, idDeRuta, useVolver } from './vistas';
import './personal.css';

type Campos = 'dni' | 'nombres' | 'apellidos' | 'telefono' | 'fechaIngreso';
const CAMPOS: ReadonlyArray<Campos> = ['dni', 'nombres', 'apellidos', 'telefono', 'fechaIngreso'];
type Errores = Partial<Record<Campos, string>>;

const MENSAJE_SOLO_ADMIN = 'Solo el administrador puede registrar o editar trabajadores.';

/** `/personal/trabajadores/nuevo` registra; `/personal/trabajadores/:id` edita. Escribir es solo del administrador. */
export function FormularioTrabajador() {
  const id = idDeRuta(useParams().id);
  return (
    <SoloAdmin titulo="Trabajador" mensaje={MENSAJE_SOLO_ADMIN}>
      {id === undefined ? <Pagina /> : id === null ? <NoEncontrado /> : <Editar id={id} />}
    </SoloAdmin>
  );
}

const NoEncontrado = () => <PaginaConMensaje titulo="Trabajador" mensaje="No encontramos a ese trabajador" />;

function Editar({ id }: { id: number }) {
  const consulta = useTrabajador(id);
  if (consulta.data === undefined) {
    if (consulta.error instanceof ErrorDeApi && consulta.error.estado === 404) return <NoEncontrado />;
    return (
      <div className="personal">
        <CabeceraDePagina titulo="Trabajador" />
        {consulta.isError ? (
          <div role="alert" className="panel-error">
            <p>{mensajeDeError(consulta.error, 'No se pudo cargar al trabajador')}</p>
            <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
            <VolverAPersonal />
          </div>
        ) : (
          <p aria-busy="true">Cargando…</p>
        )}
      </div>
    );
  }
  return <Pagina trabajador={consulta.data} />;
}

function Pagina({ trabajador }: { trabajador?: Trabajador }) {
  const navegar = useNavigate();
  const volver = useVolver();
  const acciones = useAccionesDePersonal();
  const [dni, fijarDni] = useCampoEditable('');
  const [nombres, fijarNombres] = useCampoEditable(trabajador?.nombres ?? '');
  const [apellidos, fijarApellidos] = useCampoEditable(trabajador?.apellidos ?? '');
  const [telefono, fijarTelefono] = useCampoEditable(trabajador?.telefono ?? '');
  const [ingreso, fijarIngreso] = useCampoEditable('');
  const [activo, fijarActivo] = useCampoEditable(trabajador?.activo ?? true);
  const [errores, setErrores] = useState<Errores>({});
  const [general, setGeneral] = useState<string | undefined>();
  const [pendiente, setPendiente] = useState(false);

  const limpiar = (campo: Campos) => setErrores((previos) => ({ ...previos, [campo]: undefined }));

  async function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (pendiente) return;
    setGeneral(undefined);
    // Las mismas validaciones que Django; la API vuelve a decidir.
    const encontrados: Errores = {
      ...(trabajador === undefined && !/^\d{8}$/.test(dni.trim()) && { dni: 'El DNI tiene 8 dígitos.' }),
      ...(nombres.trim() === '' && { nombres: 'Escribe los nombres.' }),
      ...(nombres.trim().length > 80 && { nombres: 'Los nombres admiten hasta 80 caracteres.' }),
      ...(apellidos.trim() === '' && { apellidos: 'Escribe los apellidos.' }),
      ...(apellidos.trim().length > 80 && { apellidos: 'Los apellidos admiten hasta 80 caracteres.' }),
      ...(telefono.trim() !== '' && !/^\+?\d{6,15}$/.test(telefono.trim()) && { telefono: 'Solo números, de 6 a 15 dígitos.' }),
      ...(trabajador === undefined && ingreso > hoyEnLima() && { fechaIngreso: 'La fecha de ingreso no puede ser futura.' }),
    };
    setErrores(encontrados);
    if (Object.keys(encontrados).length > 0) return;

    setPendiente(true);
    try {
      // Lo vacío no viaja (como en Django): la API trata la ausencia como «sin dato».
      const comunes = {
        nombres: nombres.trim(),
        apellidos: apellidos.trim(),
        ...(telefono.trim() !== '' && { telefono: telefono.trim() }),
      };
      const guardado =
        trabajador === undefined
          ? await acciones.crearTrabajador({ dni: dni.trim(), ...comunes, ...(ingreso !== '' && { fechaIngreso: ingreso }) })
          : await acciones.actualizarTrabajador(trabajador.id ?? 0, { ...comunes, activo });
      // Desde Programación, un trabajador nuevo sigue a crear su cuenta de operador y luego vuelve allí.
      if (volver !== null && trabajador === undefined && guardado.id != null) {
        navegar(`/personal/cuentas/nueva?trabajador=${guardado.id}&volver=${encodeURIComponent(volver)}`);
      } else {
        navegar(volver ?? '/personal', { state: { aviso: `${guardado.nombreCompleto} guardado.` } });
      }
    } catch (fallo) {
      const { campos, general: mensaje } = erroresDeApi(fallo, CAMPOS, 'No se pudo guardar al trabajador; inténtalo de nuevo', (error) =>
        error.detalle.includes('DNI') ? 'dni' : undefined,
      );
      setErrores(campos);
      setGeneral(mensaje);
    } finally {
      setPendiente(false);
    }
  }

  const titulo = trabajador === undefined ? 'Nuevo trabajador' : `Editar a ${trabajador.nombreCompleto}`;
  const mensaje = (campo: Campos) => (errores[campo] === undefined ? {} : { error: errores[campo] });

  return (
    <div className="personal">
      <CabeceraDePagina titulo={titulo} />
      <form className="g-tarjeta personal-formulario" aria-label={titulo} noValidate onSubmit={(e) => void enviar(e)}>
        <div className="personal-campos">
          {trabajador === undefined && (
            <Campo etiqueta="DNI" {...mensaje('dni')}>
              <input
                name="dni"
                inputMode="numeric"
                autoComplete="off"
                maxLength={8}
                value={dni}
                onChange={(e) => {
                  fijarDni(e.target.value);
                  limpiar('dni');
                }}
              />
            </Campo>
          )}
          <Campo etiqueta="Nombres" {...mensaje('nombres')}>
            <input
              name="nombres"
              autoComplete="off"
              value={nombres}
              onChange={(e) => {
                fijarNombres(e.target.value);
                limpiar('nombres');
              }}
            />
          </Campo>
          <Campo etiqueta="Apellidos" {...mensaje('apellidos')}>
            <input
              name="apellidos"
              autoComplete="off"
              value={apellidos}
              onChange={(e) => {
                fijarApellidos(e.target.value);
                limpiar('apellidos');
              }}
            />
          </Campo>
          <Campo etiqueta="Teléfono" {...mensaje('telefono')}>
            <input
              type="tel"
              name="telefono"
              autoComplete="off"
              value={telefono}
              onChange={(e) => {
                fijarTelefono(e.target.value);
                limpiar('telefono');
              }}
            />
          </Campo>
          {trabajador === undefined && (
            <Campo etiqueta="Fecha de ingreso" ayuda="Sin fecha, hoy." {...mensaje('fechaIngreso')}>
              <input
                type="date"
                name="fechaIngreso"
                value={ingreso}
                onChange={(e) => {
                  fijarIngreso(e.target.value);
                  limpiar('fechaIngreso');
                }}
              />
            </Campo>
          )}
          {trabajador !== undefined && (
            <label className="personal-activo">
              <input type="checkbox" name="activo" checked={activo} onChange={(e) => fijarActivo(e.target.checked)} />
              Activo
            </label>
          )}
        </div>
        {general !== undefined && (
          <p role="alert" className="g-campo__error">
            {general}
          </p>
        )}
        <div className="personal-botones">
          <Boton type="submit" variante="primario" disabled={pendiente}>
            Guardar
          </Boton>
          <VolverAPersonal texto="Cancelar" />
        </div>
      </form>
    </div>
  );
}

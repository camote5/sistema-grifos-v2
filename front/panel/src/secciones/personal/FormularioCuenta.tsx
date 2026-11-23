import { ErrorDeApi } from '@grifo/compartido/api';
import { Boton, Campo } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import { useNavigate, useParams, useSearchParams } from 'react-router';
import { mensajeDeError } from '../../componentes/Aviso';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { PaginaConMensaje, SoloAdmin } from '../../componentes/SoloAdmin';
import { useCampoEditable } from '../../componentes/useCampoEditable';
import { useAccionesDePersonal, useCuenta, useTrabajadores } from '../../consultas/usePersonal';
import type { Cuenta } from '../../consultas/usePersonal';
import { erroresDeApi } from './errores';
import { ROLES_DE_CUENTA } from './etiquetas';
import { VolverAPersonal, idDeRuta, useVolver } from './vistas';
import './personal.css';

type Campos = 'username' | 'email' | 'password' | 'rol' | 'trabajadorId';
const CAMPOS: ReadonlyArray<Campos> = ['username', 'email', 'password', 'rol', 'trabajadorId'];
type Errores = Partial<Record<Campos, string>>;

const MENSAJE_SOLO_ADMIN = 'Solo el administrador puede gestionar las cuentas de acceso.';
const MENSAJE_CLAVE = 'La contraseña debe tener entre 8 y 72 caracteres.';
const MENSAJE_PIN = 'El PIN tiene de 4 a 6 dígitos.';
const claveValida = (texto: string) => texto.length >= 8 && texto.length <= 72;

/** `/personal/cuentas/nueva` crea; `/personal/cuentas/:id` edita y trae contraseña y PIN. Solo el administrador. */
export function FormularioCuenta() {
  const id = idDeRuta(useParams().id);
  return (
    <SoloAdmin titulo="Cuenta de acceso" mensaje={MENSAJE_SOLO_ADMIN}>
      {id === undefined ? <Pagina /> : id === null ? <NoEncontrada /> : <Editar id={id} />}
    </SoloAdmin>
  );
}

const NoEncontrada = () => <PaginaConMensaje titulo="Cuenta de acceso" mensaje="No encontramos esa cuenta" />;

function Editar({ id }: { id: number }) {
  const consulta = useCuenta(id);
  if (consulta.data === undefined) {
    if (consulta.error instanceof ErrorDeApi && consulta.error.estado === 404) return <NoEncontrada />;
    return (
      <div className="personal">
        <CabeceraDePagina titulo="Cuenta de acceso" />
        {consulta.isError ? (
          <div role="alert" className="panel-error">
            <p>{mensajeDeError(consulta.error, 'No se pudo cargar la cuenta')}</p>
            <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
            <VolverAPersonal />
          </div>
        ) : (
          <p aria-busy="true">Cargando…</p>
        )}
      </div>
    );
  }
  return <Pagina cuenta={consulta.data} />;
}

function Pagina({ cuenta }: { cuenta?: Cuenta }) {
  const navegar = useNavigate();
  const volver = useVolver();
  // Desde Programación: `?trabajador=<id>` llega con ese trabajador elegido.
  const previo = idDeRuta(useSearchParams()[0].get('trabajador') ?? undefined);
  const acciones = useAccionesDePersonal();
  const trabajadores = useTrabajadores('');
  const [username, fijarUsername] = useCampoEditable('');
  const [email, fijarEmail] = useCampoEditable(cuenta?.email ?? '');
  const [rol, fijarRol] = useCampoEditable(cuenta?.rol ?? 'OPERADOR');
  const [trabajadorId, fijarTrabajador] = useCampoEditable(cuenta === undefined ? (typeof previo === 'number' ? String(previo) : '') : cuenta.trabajadorId == null ? '' : String(cuenta.trabajadorId));
  const [activo, fijarActivo] = useCampoEditable(cuenta?.activo ?? true);
  // La contraseña inicial solo vive en este estado mientras se escribe: al enviar se vacía y nunca se guarda.
  const [password, setPassword] = useState('');
  const [errores, setErrores] = useState<Errores>({});
  const [general, setGeneral] = useState<string | undefined>();
  const [pendiente, setPendiente] = useState(false);

  // Los trabajadores activos; el vinculado a esta cuenta se conserva aunque ya esté de baja.
  const opciones = (trabajadores.data ?? []).filter((t) => t.activo || String(t.id) === trabajadorId);
  const limpiar = (campo: Campos) => setErrores((previos) => ({ ...previos, [campo]: undefined }));

  async function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (pendiente) return;
    setGeneral(undefined);
    const encontrados: Errores = {
      ...(cuenta === undefined && !/^[A-Za-z0-9._-]{3,40}$/.test(username.trim()) && { username: 'Usa letras, números, punto o guion (3 a 40).' }),
      ...(email.trim() !== '' && !/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email.trim()) && { email: 'Escribe un correo válido.' }),
      ...(cuenta === undefined && !claveValida(password) && { password: MENSAJE_CLAVE }),
    };
    setErrores(encontrados);
    if (Object.keys(encontrados).length > 0) return;

    const clave = password;
    setPassword('');
    setPendiente(true);
    try {
      const comunes = {
        rol,
        ...(email.trim() !== '' && { email: email.trim() }),
        ...(trabajadorId !== '' && { trabajadorId: Number(trabajadorId) }),
      };
      const guardada =
        cuenta === undefined
          ? await acciones.crearCuenta({ username: username.trim(), password: clave, ...comunes })
          : await acciones.actualizarCuenta(cuenta.id ?? 0, { ...comunes, activo });
      navegar(volver ?? '/personal', { state: { aviso: `Cuenta ${guardada.username} guardada.` } });
    } catch (fallo) {
      const { campos, general: mensaje } = erroresDeApi(fallo, CAMPOS, 'No se pudo guardar la cuenta; inténtalo de nuevo', (error) =>
        /correo/i.test(error.detalle) ? 'email' : /nombre/i.test(error.detalle) ? 'username' : undefined,
      );
      setErrores(campos);
      setGeneral(mensaje);
    } finally {
      setPendiente(false);
    }
  }

  const titulo = cuenta === undefined ? 'Nueva cuenta de acceso' : `Cuenta ${cuenta.username}`;
  const mensaje = (campo: Campos) => (errores[campo] === undefined ? {} : { error: errores[campo] });

  return (
    <div className="personal">
      <CabeceraDePagina titulo={titulo} />
      <div className="personal-columnas">
        <form className="g-tarjeta personal-formulario" aria-label={titulo} noValidate onSubmit={(e) => void enviar(e)}>
          <div className="personal-campos">
            {cuenta === undefined && (
              <Campo etiqueta="Usuario" {...mensaje('username')}>
                <input
                  name="username"
                  autoComplete="off"
                  autoCapitalize="none"
                  spellCheck={false}
                  value={username}
                  onChange={(e) => {
                    fijarUsername(e.target.value);
                    limpiar('username');
                  }}
                />
              </Campo>
            )}
            <Campo etiqueta="Correo" {...mensaje('email')}>
              <input
                type="email"
                name="email"
                autoComplete="off"
                value={email}
                onChange={(e) => {
                  fijarEmail(e.target.value);
                  limpiar('email');
                }}
              />
            </Campo>
            {cuenta === undefined && (
              <Campo etiqueta="Contraseña inicial" {...mensaje('password')}>
                <input
                  type="password"
                  name="password"
                  autoComplete="new-password"
                  value={password}
                  onChange={(e) => {
                    setPassword(e.target.value);
                    limpiar('password');
                  }}
                />
              </Campo>
            )}
            <Campo etiqueta="Rol" {...mensaje('rol')}>
              <select name="rol" value={rol} onChange={(e) => fijarRol(e.target.value)}>
                {ROLES_DE_CUENTA.map((r) => (
                  <option key={r.valor} value={r.valor}>
                    {r.nombre}
                  </option>
                ))}
              </select>
            </Campo>
            <Campo etiqueta="Trabajador" ayuda="Obligatorio para los operadores." {...mensaje('trabajadorId')}>
              <select name="trabajadorId" value={trabajadorId} onChange={(e) => fijarTrabajador(e.target.value)}>
                <option value="">— Sin trabajador —</option>
                {opciones.map((t) => (
                  <option key={t.id} value={String(t.id)}>
                    {`${t.nombreCompleto} · DNI ${t.dni}${t.username == null ? '' : ` (cuenta ${t.username})`}`}
                  </option>
                ))}
              </select>
            </Campo>
            {cuenta !== undefined && (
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
        {cuenta !== undefined && (
          <div className="personal-lateral">
            <RestablecerClave id={cuenta.id ?? 0} />
            {cuenta.rol === 'OPERADOR' && <AsignarPin id={cuenta.id ?? 0} tienePin={cuenta.tienePin === true} />}
          </div>
        )}
      </div>
    </div>
  );
}

type Resultado = { tipo: 'ok' | 'error'; texto: string };

/** Contraseña nueva: se envía y el campo se vacía en cualquier caso; nada se guarda en el navegador. */
function RestablecerClave({ id }: { id: number }) {
  const acciones = useAccionesDePersonal();
  const [clave, setClave] = useState('');
  const [error, setError] = useState<string | undefined>();
  const [resultado, setResultado] = useState<Resultado | undefined>();
  const [pendiente, setPendiente] = useState(false);

  async function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (pendiente) return;
    setResultado(undefined);
    if (!claveValida(clave)) {
      setError(MENSAJE_CLAVE);
      return;
    }
    setError(undefined);
    const enviada = clave;
    setClave('');
    setPendiente(true);
    try {
      await acciones.restablecerClave(id, enviada);
      setResultado({ tipo: 'ok', texto: 'Contraseña restablecida. Entrégasela a la persona para que la cambie.' });
    } catch (fallo) {
      setResultado({ tipo: 'error', texto: mensajeDeError(fallo, 'No se pudo restablecer la contraseña; inténtalo de nuevo') });
    } finally {
      setPendiente(false);
    }
  }

  return (
    <section aria-labelledby="personal-clave" className="g-tarjeta personal-tarjeta">
      <h2 id="personal-clave" className="g-tarjeta__titulo">
        Restablecer contraseña
      </h2>
      <p className="personal-ayuda">Para cuando la persona la olvidó. Luego podrá cambiarla desde su sesión.</p>
      <form noValidate onSubmit={(e) => void enviar(e)} className="personal-tarjeta">
        <Campo etiqueta="Contraseña nueva" {...(error !== undefined && { error })}>
          <input
            type="password"
            name="password"
            autoComplete="new-password"
            value={clave}
            onChange={(e) => {
              setClave(e.target.value);
              setError(undefined);
            }}
          />
        </Campo>
        <Resultado resultado={resultado} />
        <div>
          <Boton type="submit" disabled={pendiente}>
            Restablecer
          </Boton>
        </div>
      </form>
    </section>
  );
}

/** PIN de 4 a 6 dígitos del operador (la terminal): validado antes de enviar y vaciado al enviar. */
function AsignarPin({ id, tienePin }: { id: number; tienePin: boolean }) {
  const acciones = useAccionesDePersonal();
  const [pin, setPin] = useState('');
  const [error, setError] = useState<string | undefined>();
  const [resultado, setResultado] = useState<Resultado | undefined>();
  const [pendiente, setPendiente] = useState(false);

  async function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (pendiente) return;
    setResultado(undefined);
    if (!/^\d{4,6}$/.test(pin)) {
      setError(MENSAJE_PIN);
      return;
    }
    setError(undefined);
    const enviado = pin;
    setPin('');
    setPendiente(true);
    try {
      await acciones.asignarPin(id, enviado);
      setResultado({ tipo: 'ok', texto: 'PIN asignado. El operador ya puede entrar a la terminal tocando su nombre.' });
    } catch (fallo) {
      setResultado({ tipo: 'error', texto: mensajeDeError(fallo, 'No se pudo asignar el PIN; inténtalo de nuevo') });
    } finally {
      setPendiente(false);
    }
  }

  return (
    <section aria-labelledby="personal-pin" className="g-tarjeta personal-tarjeta">
      <h2 id="personal-pin" className="g-tarjeta__titulo">
        PIN de la terminal
      </h2>
      <p className="personal-ayuda">
        {tienePin
          ? 'Tiene PIN. Asignar uno nuevo reemplaza el anterior y quita el bloqueo.'
          : 'Sin PIN: solo puede entrar con usuario y contraseña.'}{' '}
        En la terminal toca su nombre y escribe el PIN. No se aceptan PIN obvios (1111, 1234).
      </p>
      <form noValidate onSubmit={(e) => void enviar(e)} className="personal-tarjeta">
        <Campo etiqueta="PIN nuevo (4 a 6 dígitos)" {...(error !== undefined && { error })}>
          <input
            type="password"
            name="pin"
            inputMode="numeric"
            autoComplete="off"
            value={pin}
            onChange={(e) => {
              setPin(e.target.value);
              setError(undefined);
            }}
          />
        </Campo>
        <Resultado resultado={resultado} />
        <div>
          <Boton type="submit" disabled={pendiente}>
            Asignar PIN
          </Boton>
        </div>
      </form>
    </section>
  );
}

function Resultado({ resultado }: { resultado: Resultado | undefined }) {
  return (
    <>
      <p role="status" className="personal-ayuda">
        {resultado?.tipo === 'ok' ? resultado.texto : ''}
      </p>
      {resultado?.tipo === 'error' && (
        <p role="alert" className="g-campo__error">
          {resultado.texto}
        </p>
      )}
    </>
  );
}

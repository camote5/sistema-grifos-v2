import { ErrorDeApi } from '@grifo/compartido/api';
import { Boton, Campo } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router';
import { mensajeDeError } from '../../componentes/Aviso';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { erroresDeApi } from '../../componentes/erroresDeApi';
import { PaginaConMensaje, SoloAdmin } from '../../componentes/SoloAdmin';
import { decimal, efectivoComoTexto, validarMonto } from '../../componentes/texto';
import { useCampoEditable } from '../../componentes/useCampoEditable';
import { useAccionesDeCliente, useCliente } from '../../consultas/useClientes';
import type { Cliente } from '../../consultas/useClientes';
import './clientes.css';

const VOLVER = { a: '/clientes', texto: 'Volver a Clientes' };
type Campos = 'ruc' | 'razonSocial' | 'direccion' | 'telefono' | 'email' | 'limiteCredito';
const CAMPOS: ReadonlyArray<Campos> = ['ruc', 'razonSocial', 'direccion', 'telefono', 'email', 'limiteCredito'];
type Errores = Partial<Record<Campos, string>>;

const NoEncontrado = () => <PaginaConMensaje titulo="Cliente" mensaje="No encontramos ese cliente" volver={VOLVER} />;

/** `/clientes/nuevo` registra; `/clientes/:id` edita. Escribir es solo del administrador. */
export function FormularioCliente() {
  const { id } = useParams();
  const numero = id === undefined ? undefined : Number(id);
  return (
    <SoloAdmin titulo="Cliente" mensaje="Solo el administrador puede registrar o editar clientes." volver={VOLVER}>
      {numero === undefined ? (
        <Pagina />
      ) : !Number.isInteger(numero) || numero <= 0 ? (
        <NoEncontrado />
      ) : (
        <Editar id={numero} />
      )}
    </SoloAdmin>
  );
}

function Editar({ id }: { id: number }) {
  const consulta = useCliente(id);
  if (consulta.data === undefined) {
    if (consulta.error instanceof ErrorDeApi && consulta.error.estado === 404) return <NoEncontrado />;
    return (
      <div className="clientes">
        <CabeceraDePagina titulo="Cliente" />
        {consulta.isError ? (
          <div role="alert" className="panel-error">
            <p>{mensajeDeError(consulta.error, 'No se pudo cargar el cliente')}</p>
            <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
          </div>
        ) : (
          <p aria-busy="true">Cargando…</p>
        )}
      </div>
    );
  }
  return <Pagina cliente={consulta.data} />;
}

const MAXIMO = { razonSocial: 150, direccion: 200, telefono: 15, email: 120 } as const;

function Pagina({ cliente }: { cliente?: Cliente }) {
  const navegar = useNavigate();
  const { search } = useLocation();
  const acciones = useAccionesDeCliente();
  const [errores, setErrores] = useState<Errores>({});
  const [general, setGeneral] = useState<string | undefined>();
  // Cada campo sigue a los datos del cliente hasta que se edita (otro administrador, un refresco).
  const [ruc, setRuc] = useCampoEditable('');
  const [razonSocial, setRazonSocial] = useCampoEditable(cliente?.razonSocial ?? '');
  const [direccion, setDireccion] = useCampoEditable(cliente?.direccion ?? '');
  const [telefono, setTelefono] = useCampoEditable(cliente?.telefono ?? '');
  const [email, setEmail] = useCampoEditable(cliente?.email ?? '');
  const [limite, setLimite] = useCampoEditable(decimal(cliente?.limiteCredito) ?? '0');
  const [activo, setActivo] = useCampoEditable(cliente?.activo ?? true);
  const pendiente = acciones.crear.isPending || acciones.actualizar.isPending;
  const titulo = cliente === undefined ? 'Nuevo cliente con crédito' : (cliente.razonSocial ?? 'Cliente');

  async function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (pendiente) return;
    setGeneral(undefined);
    const encontrados: Errores = {
      ...(cliente === undefined && !/^\d{11}$/.test(ruc.trim()) && { ruc: 'El RUC tiene 11 dígitos.' }),
      ...(cliente !== undefined && razonSocial.trim() === '' && { razonSocial: 'La razón social es obligatoria.' }),
      ...(razonSocial.length > MAXIMO.razonSocial && { razonSocial: `La razón social admite hasta ${MAXIMO.razonSocial} caracteres.` }),
      ...(direccion.length > MAXIMO.direccion && { direccion: `La dirección admite hasta ${MAXIMO.direccion} caracteres.` }),
      ...(telefono.length > MAXIMO.telefono && { telefono: `El teléfono admite hasta ${MAXIMO.telefono} caracteres.` }),
      ...(email.trim() !== '' && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim()) && { email: 'El correo no tiene un formato válido.' }),
    };
    const deLimite = validarMonto(limite, 'el límite');
    if (deLimite !== null) encontrados.limiteCredito = deLimite;
    setErrores(encontrados);
    if (Object.keys(encontrados).length > 0) return;

    // Lo que no se escribió no viaja (como en Django): la API lo toma como ausente.
    const opcional = (texto: string) => (texto.trim() === '' ? {} : { value: texto.trim() });
    const datos = {
      telefono: opcional(telefono).value,
      email: opcional(email).value,
      limite: efectivoComoTexto(limite),
    };
    try {
      const guardado =
        cliente === undefined
          ? await acciones.crear.mutateAsync({
              ruc: ruc.trim(),
              limite: datos.limite,
              ...(datos.telefono !== undefined && { telefono: datos.telefono }),
              ...(datos.email !== undefined && { email: datos.email }),
            })
          : await acciones.actualizar.mutateAsync({
              id: cliente.id ?? 0,
              razonSocial: razonSocial.trim(),
              limite: datos.limite,
              activo,
              ...(opcional(direccion).value !== undefined && { direccion: opcional(direccion).value }),
              ...(datos.telefono !== undefined && { telefono: datos.telefono }),
              ...(datos.email !== undefined && { email: datos.email }),
            });
      navegar({ pathname: '/clientes', search }, { state: { aviso: `${guardado.razonSocial ?? 'Cliente'} guardado.` } });
    } catch (fallo) {
      const { campos, general: mensaje } = erroresDeApi(fallo, CAMPOS, 'No se pudo guardar el cliente; inténtalo de nuevo', (error) =>
        /ruc/i.test(error.detalle) ? 'ruc' : undefined,
      );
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
    <div className="clientes">
      <CabeceraDePagina titulo={titulo} subtitulo={cliente === undefined ? undefined : `RUC ${cliente.ruc}`} />
      <form className="g-tarjeta clientes-formulario" aria-label={titulo} noValidate onSubmit={(e) => void enviar(e)}>
        <div className="clientes-campos">
          {cliente === undefined ? (
            <Campo
              etiqueta="RUC"
              ayuda="La razón social y la dirección fiscal se toman de SUNAT. El RUC debe existir y estar ACTIVO."
              {...error('ruc')}
            >
              <input name="ruc" inputMode="numeric" maxLength={11} autoComplete="off" value={ruc} onChange={alEscribir('ruc', setRuc)} />
            </Campo>
          ) : (
            <>
              <Campo etiqueta="Razón social" {...error('razonSocial')}>
                <input name="razonSocial" maxLength={MAXIMO.razonSocial} autoComplete="off" value={razonSocial} onChange={alEscribir('razonSocial', setRazonSocial)} />
              </Campo>
              <Campo etiqueta="Dirección" {...error('direccion')}>
                <input name="direccion" maxLength={MAXIMO.direccion} autoComplete="off" value={direccion} onChange={alEscribir('direccion', setDireccion)} />
              </Campo>
            </>
          )}
          <Campo etiqueta="Teléfono" {...error('telefono')}>
            <input name="telefono" type="tel" maxLength={MAXIMO.telefono} autoComplete="off" value={telefono} onChange={alEscribir('telefono', setTelefono)} />
          </Campo>
          <Campo etiqueta="Correo" {...error('email')}>
            <input name="email" type="email" maxLength={MAXIMO.email} autoComplete="off" value={email} onChange={alEscribir('email', setEmail)} />
          </Campo>
          <Campo etiqueta="Límite de crédito (S/)" {...error('limiteCredito')}>
            <input name="limiteCredito" inputMode="decimal" autoComplete="off" value={limite} onChange={alEscribir('limiteCredito', setLimite)} />
          </Campo>
          {cliente !== undefined && (
            <label className="clientes-activo">
              <input type="checkbox" name="activo" checked={activo} onChange={(e) => setActivo(e.target.checked)} />
              Activo
            </label>
          )}
        </div>
        {general !== undefined && (
          <p role="alert" className="g-campo__error">
            {general}
          </p>
        )}
        <div className="clientes-botones">
          <Boton type="submit" variante="primario" disabled={pendiente}>
            {cliente === undefined ? 'Registrar cliente' : 'Guardar'}
          </Boton>
          <Link className="g-boton g-boton--secundario clientes-enlace" to={{ pathname: VOLVER.a, search }}>
            {VOLVER.texto}
          </Link>
        </div>
      </form>
    </div>
  );
}

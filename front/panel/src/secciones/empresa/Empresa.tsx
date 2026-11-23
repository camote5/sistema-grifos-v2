import { ErrorDeApi } from '@grifo/compartido/api';
import { Boton, Campo } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import { Link, useLocation, useNavigate } from 'react-router';
import { mensajeDeError } from '../../componentes/Aviso';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { erroresDeApi } from '../../componentes/erroresDeApi';
import { SoloAdmin } from '../../componentes/SoloAdmin';
import { useCampoEditable } from '../../componentes/useCampoEditable';
import { useEmpresa, useGuardarEmpresa } from '../../consultas/useEstaciones';
import type { DatosDeEmpresa } from '../../consultas/useEstaciones';
import './empresa.css';

type Campos = 'ruc' | 'razonSocial' | 'nombreComercial' | 'direccionFiscal' | 'ubigeo';
const CAMPOS: ReadonlyArray<Campos> = ['ruc', 'razonSocial', 'nombreComercial', 'direccionFiscal', 'ubigeo'];
type Errores = Partial<Record<Campos, string>>;

/** Los datos de la empresa emisora: salen en cada comprobante. Solo el administrador los cambia. */
export function Empresa() {
  return (
    <SoloAdmin
      titulo="Empresa emisora"
      mensaje="Solo el administrador puede cambiar los datos de la empresa emisora."
      volver={{ a: '/estaciones', texto: 'Volver a Estaciones' }}
    >
      <Cargar />
    </SoloAdmin>
  );
}

function Cargar() {
  const consulta = useEmpresa();
  // Un 404 es «aún no registrada»: el formulario empieza vacío.
  const sinRegistrar = consulta.error instanceof ErrorDeApi && consulta.error.estado === 404;
  if (consulta.data === undefined && !sinRegistrar) {
    return (
      <div className="empresa">
        <CabeceraDePagina titulo="Empresa emisora" />
        {consulta.isError ? (
          <div role="alert" className="panel-error">
            <p>{mensajeDeError(consulta.error, 'No se pudieron cargar los datos de la empresa')}</p>
            <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
          </div>
        ) : (
          <p aria-busy="true">Cargando…</p>
        )}
      </div>
    );
  }
  return <Formulario empresa={consulta.data} />;
}

function Formulario({ empresa }: { empresa?: DatosDeEmpresa | undefined }) {
  const navegar = useNavigate();
  const { search } = useLocation();
  const guardar = useGuardarEmpresa();
  const [errores, setErrores] = useState<Errores>({});
  const [general, setGeneral] = useState<string | undefined>();
  const [ruc, setRuc] = useCampoEditable(empresa?.ruc ?? '');
  const [razonSocial, setRazonSocial] = useCampoEditable(empresa?.razonSocial ?? '');
  const [nombreComercial, setNombreComercial] = useCampoEditable(empresa?.nombreComercial ?? '');
  const [direccionFiscal, setDireccionFiscal] = useCampoEditable(empresa?.direccionFiscal ?? '');
  const [ubigeo, setUbigeo] = useCampoEditable(empresa?.ubigeo ?? '');

  async function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (guardar.isPending) return;
    setGeneral(undefined);
    const encontrados: Errores = {
      ...(!/^\d{11}$/.test(ruc.trim()) && { ruc: 'El RUC tiene 11 dígitos.' }),
      ...(razonSocial.trim() === '' && { razonSocial: 'Escribe la razón social.' }),
      ...(direccionFiscal.trim() === '' && { direccionFiscal: 'Escribe la dirección fiscal.' }),
      ...(ubigeo.trim() !== '' && !/^\d{6}$/.test(ubigeo.trim()) && { ubigeo: 'Tiene 6 dígitos.' }),
    };
    setErrores(encontrados);
    if (Object.keys(encontrados).length > 0) return;
    try {
      // Los opcionales vacíos no se envían (la API los guarda como ausentes).
      await guardar.mutateAsync({
        ruc: ruc.trim(),
        razonSocial: razonSocial.trim(),
        direccionFiscal: direccionFiscal.trim(),
        ...(nombreComercial.trim() !== '' && { nombreComercial: nombreComercial.trim() }),
        ...(ubigeo.trim() !== '' && { ubigeo: ubigeo.trim() }),
      });
      navegar({ pathname: '/estaciones', search }, { state: { aviso: 'Datos de la empresa guardados.' } });
    } catch (fallo) {
      const { campos, general: mensaje } = erroresDeApi(fallo, CAMPOS, 'No se pudieron guardar los datos; inténtalo de nuevo');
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
    <div className="empresa">
      <CabeceraDePagina titulo="Empresa emisora" />
      <form className="g-tarjeta empresa-formulario" aria-label="Empresa emisora" noValidate onSubmit={(e) => void enviar(e)}>
        <p className="empresa-ayuda">Estos datos salen en cada comprobante. Sin ellos no se puede enviar nada a SUNAT.</p>
        <div className="empresa-campos">
          <Campo etiqueta="RUC" {...error('ruc')}>
            <input name="ruc" inputMode="numeric" maxLength={11} autoComplete="off" value={ruc} onChange={alEscribir('ruc', setRuc)} />
          </Campo>
          <Campo etiqueta="Razón social" {...error('razonSocial')}>
            <input name="razonSocial" maxLength={150} autoComplete="off" value={razonSocial} onChange={alEscribir('razonSocial', setRazonSocial)} />
          </Campo>
          <Campo etiqueta="Nombre comercial" {...error('nombreComercial')}>
            <input name="nombreComercial" maxLength={100} autoComplete="off" value={nombreComercial} onChange={alEscribir('nombreComercial', setNombreComercial)} />
          </Campo>
          <Campo etiqueta="Dirección fiscal" {...error('direccionFiscal')}>
            <input name="direccionFiscal" maxLength={200} autoComplete="off" value={direccionFiscal} onChange={alEscribir('direccionFiscal', setDireccionFiscal)} />
          </Campo>
          <Campo etiqueta="Ubigeo" {...error('ubigeo')}>
            <input name="ubigeo" inputMode="numeric" maxLength={6} autoComplete="off" value={ubigeo} onChange={alEscribir('ubigeo', setUbigeo)} />
          </Campo>
        </div>
        {general !== undefined && (
          <p role="alert" className="g-campo__error">
            {general}
          </p>
        )}
        <div className="empresa-botones">
          <Boton type="submit" variante="primario" disabled={guardar.isPending}>
            Guardar
          </Boton>
          <Link className="g-boton g-boton--secundario empresa-enlace" to={{ pathname: '/estaciones', search }}>
            Volver a Estaciones
          </Link>
        </div>
      </form>
    </div>
  );
}

import { Boton, Campo, Pastilla, Tabla } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import { mensajeDeError, operar } from '../../componentes/Aviso';
import type { Aviso } from '../../componentes/Aviso';
import { Dinero } from '../../componentes/Dinero';
import { erroresDeApi } from '../../componentes/erroresDeApi';
import { decimal, efectivoComoTexto, validarMonto } from '../../componentes/texto';
import { useAccionesDeUnidades, useUnidades } from '../../consultas/useUnidades';
import type { Unidad } from '../../consultas/useUnidades';
import { useCombustibles } from '../../consultas/useTanques';

type Campos = 'placa' | 'descripcion' | 'topePorCarga' | 'topePorDia';
const CAMPOS: ReadonlyArray<Campos> = ['placa', 'descripcion', 'topePorCarga', 'topePorDia'];
type Errores = Partial<Record<Campos, string | undefined>>;

const Tope = ({ valor }: { valor: number | undefined }) => (valor == null ? <span>—</span> : <Dinero valor={valor} />);

/** Unidades autorizadas de la empresa. Las ven ADMIN y DUENO; agregar y dar de baja es del administrador. */
export function Unidades({ clienteId, esAdmin, alAvisar }: { clienteId: number; esAdmin: boolean; alAvisar: (aviso: Aviso) => void }) {
  const consulta = useUnidades(clienteId);
  const acciones = useAccionesDeUnidades(clienteId);

  // «Dar de baja / Reactivar» reenvía la unidad igual y solo cambia `activa` (los topes siguen como texto).
  const cambiarEstado = (u: Unidad) =>
    void operar(
      () =>
        acciones.actualizar.mutateAsync({
          unidadId: u.id ?? 0,
          placa: u.placa ?? '',
          productos: u.productos ?? [],
          activa: u.activa !== true,
          ...(u.descripcion != null && { descripcion: u.descripcion }),
          ...(decimal(u.topePorCarga) !== null && { topePorCarga: decimal(u.topePorCarga) ?? '' }),
          ...(decimal(u.topePorDia) !== null && { topePorDia: decimal(u.topePorDia) ?? '' }),
        }),
      (guardada) => `Placa ${guardada.placa ?? u.placa} guardada.`,
      alAvisar,
    );

  return (
    <>
      <section aria-labelledby="clientes-unidades" className="g-tarjeta clientes-tabla">
        <h2 id="clientes-unidades" className="g-tarjeta__titulo">
          Unidades autorizadas
        </h2>
        {consulta.isError && (
          <div role="alert" className="panel-error">
            <p>{mensajeDeError(consulta.error, 'No se pudieron cargar las unidades')}</p>
            <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
          </div>
        )}
        {consulta.data === undefined ? (
          !consulta.isError && <p aria-busy="true">Cargando…</p>
        ) : (
          <Tabla<Unidad>
            nombre="Unidades autorizadas"
            filas={consulta.data}
            clave={(u) => u.id ?? 0}
            vacio="Sin unidades: la empresa no puede cargar a crédito hasta registrar sus placas."
            columnas={[
              { clave: 'placa', titulo: 'Placa', encabezadoDeFila: true, celda: (u) => u.placa },
              { clave: 'descripcion', titulo: 'Descripción', celda: (u) => u.descripcion ?? '—' },
              { clave: 'carga', titulo: 'Tope por carga', alinear: 'fin', celda: (u) => <Tope valor={u.topePorCarga} /> },
              { clave: 'dia', titulo: 'Tope por día', alinear: 'fin', celda: (u) => <Tope valor={u.topePorDia} /> },
              {
                clave: 'combustibles',
                titulo: 'Combustibles',
                celda: (u) => ((u.productosNombres ?? []).length === 0 ? 'Todos' : (u.productosNombres ?? []).join(', ')),
              },
              {
                clave: 'estado',
                titulo: 'Estado',
                celda: (u) => <Pastilla tono={u.activa ? 'verde' : 'gris'}>{u.activa ? 'Activa' : 'De baja'}</Pastilla>,
              },
              ...(esAdmin
                ? [
                    {
                      clave: 'acciones',
                      titulo: 'Acciones',
                      celda: (u: Unidad) => (
                        <Boton
                          disabled={acciones.actualizar.isPending}
                          aria-label={`${u.activa ? 'Dar de baja' : 'Reactivar'} ${u.placa}`}
                          onClick={() => cambiarEstado(u)}
                        >
                          {u.activa ? 'Dar de baja' : 'Reactivar'}
                        </Boton>
                      ),
                    },
                  ]
                : []),
            ]}
          />
        )}
      </section>
      {esAdmin && <AgregarUnidad clienteId={clienteId} alAvisar={alAvisar} />}
    </>
  );
}

function AgregarUnidad({ clienteId, alAvisar }: { clienteId: number; alAvisar: (aviso: Aviso) => void }) {
  const { crear } = useAccionesDeUnidades(clienteId);
  const combustibles = useCombustibles();
  const [placa, setPlaca] = useState('');
  const [descripcion, setDescripcion] = useState('');
  const [porCarga, setPorCarga] = useState('');
  const [porDia, setPorDia] = useState('');
  const [elegidos, setElegidos] = useState<number[]>([]);
  const [errores, setErrores] = useState<Errores>({});
  const [general, setGeneral] = useState<string | undefined>();

  async function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (crear.isPending) return;
    setGeneral(undefined);
    const encontrados: Errores = {
      placa: placa.trim() === '' ? 'La placa es obligatoria.' : undefined,
      descripcion: descripcion.length > 100 ? 'La descripción admite hasta 100 caracteres.' : undefined,
      topePorCarga: porCarga.trim() === '' ? undefined : (validarMonto(porCarga, 'el tope por carga', { positivo: true }) ?? undefined),
      topePorDia: porDia.trim() === '' ? undefined : (validarMonto(porDia, 'el tope por día', { positivo: true }) ?? undefined),
    };
    setErrores(encontrados);
    if (Object.values(encontrados).some((m) => m !== undefined)) return;

    try {
      const guardada = await crear.mutateAsync({
        placa: placa.trim(),
        // Ninguno marcado = lista vacía = puede cargar cualquier combustible.
        productos: elegidos,
        activa: true,
        ...(descripcion.trim() !== '' && { descripcion: descripcion.trim() }),
        ...(porCarga.trim() !== '' && { topePorCarga: efectivoComoTexto(porCarga) }),
        ...(porDia.trim() !== '' && { topePorDia: efectivoComoTexto(porDia) }),
      });
      alAvisar({ tipo: 'ok', texto: `Placa ${guardada.placa ?? placa.trim()} guardada.` });
      setPlaca('');
      setDescripcion('');
      setPorCarga('');
      setPorDia('');
      setElegidos([]);
    } catch (fallo) {
      // Un 409 (placa repetida) va junto a la placa.
      const { campos, general: mensaje } = erroresDeApi(fallo, CAMPOS, 'No se pudo guardar la unidad; inténtalo de nuevo', (e) =>
        /placa/i.test(e.detalle) ? 'placa' : undefined,
      );
      setErrores(campos);
      setGeneral(mensaje);
    }
  }

  const alEscribir = (campo: Campos, fijar: (t: string) => void) => (e: { target: { value: string } }) => {
    fijar(e.target.value);
    setErrores((previos) => ({ ...previos, [campo]: undefined }));
  };
  const error = (campo: Campos) => (errores[campo] === undefined ? {} : { error: errores[campo] });

  return (
    <form className="g-tarjeta clientes-formulario" aria-label="Agregar unidad" noValidate onSubmit={(e) => void enviar(e)}>
      <h2 className="g-tarjeta__titulo">Agregar unidad</h2>
      <div className="clientes-campos">
        <Campo etiqueta="Placa" {...error('placa')}>
          <input name="placa" maxLength={9} autoComplete="off" placeholder="ABC-123" value={placa} onChange={alEscribir('placa', setPlaca)} />
        </Campo>
        <Campo etiqueta="Descripción" {...error('descripcion')}>
          <input name="descripcion" maxLength={100} autoComplete="off" placeholder="Toyota Yaris" value={descripcion} onChange={alEscribir('descripcion', setDescripcion)} />
        </Campo>
        <Campo etiqueta="Tope por carga (S/, opcional)" {...error('topePorCarga')}>
          <input name="topePorCarga" inputMode="decimal" autoComplete="off" value={porCarga} onChange={alEscribir('topePorCarga', setPorCarga)} />
        </Campo>
        <Campo etiqueta="Tope por día (S/, opcional)" {...error('topePorDia')}>
          <input name="topePorDia" inputMode="decimal" autoComplete="off" value={porDia} onChange={alEscribir('topePorDia', setPorDia)} />
        </Campo>
      </div>
      {(combustibles.data ?? []).length > 0 && (
        <fieldset className="clientes-combustibles">
          <legend>Combustibles permitidos (ninguno marcado = todos)</legend>
          {(combustibles.data ?? []).map((p) => (
            <label key={p.id} className="clientes-activo">
              <input
                type="checkbox"
                checked={elegidos.includes(p.id ?? 0)}
                onChange={(e) => setElegidos((previos) => (e.target.checked ? [...previos, p.id ?? 0] : previos.filter((id) => id !== p.id)))}
              />
              {p.nombre}
            </label>
          ))}
        </fieldset>
      )}
      {general !== undefined && (
        <p role="alert" className="g-campo__error">
          {general}
        </p>
      )}
      <div className="clientes-botones">
        <Boton type="submit" variante="primario" disabled={crear.isPending}>
          Agregar placa
        </Boton>
      </div>
    </form>
  );
}

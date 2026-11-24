import { Boton, Campo } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import { mensajeDeError } from '../../componentes/Aviso';
import { lunesDe, periodosRapidos, sumarDias } from '../../componentes/periodo';
import { hoyEnLima } from '../../componentes/texto';
import { descargarArchivo } from '../../consultas/usePagos';

type Rango = 'dia' | 'semana' | 'mes';

/** Del día, la semana (lunes a domingo) o el mes de la fecha: las fechas `desde` y `hasta` que pide la API. */
export function rangoDeDescarga(rango: Rango, fecha: string): { desde: string; hasta: string } {
  if (rango === 'dia') return { desde: fecha, hasta: fecha };
  if (rango === 'semana') {
    const lunes = lunesDe(fecha);
    return { desde: lunes, hasta: sumarDias(lunes, 6) };
  }
  const mes = periodosRapidos(fecha).find((p) => p.nombre === 'Mes');
  return { desde: mes?.desde ?? fecha, hasta: mes?.hasta ?? fecha };
}

/** «Descargar comprobantes»: XML, CDR y un resumen CSV en un zip (ADMIN y DUENO). Se baja con la sesión. */
export function DescargaZip({ clienteId }: { clienteId: number }) {
  const [rango, setRango] = useState<Rango>('dia');
  const [fecha, setFecha] = useState(() => hoyEnLima());
  const [error, setError] = useState<string | undefined>();
  const [aviso, setAviso] = useState<string | undefined>();
  const [pendiente, setPendiente] = useState(false);

  async function descargar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (pendiente) return;
    setError(undefined);
    setAviso(undefined);
    if (!/^\d{4}-\d{2}-\d{2}$/.test(fecha)) {
      setError('Elige una fecha.');
      return;
    }
    const { desde, hasta } = rangoDeDescarga(rango, fecha);
    setPendiente(true);
    try {
      const nombre = await descargarArchivo(`/api/v1/clientes/${clienteId}/comprobantes/descarga?${new URLSearchParams({ desde, hasta })}`, `comprobantes-${desde}-${hasta}.zip`);
      setAviso(`Descargado «${nombre}».`);
    } catch (fallo) {
      setError(mensajeDeError(fallo, 'No se pudo descargar el zip; inténtalo de nuevo'));
    } finally {
      setPendiente(false);
    }
  }

  return (
    <form className="g-tarjeta clientes-formulario" aria-label="Descargar comprobantes" noValidate onSubmit={(e) => void descargar(e)}>
      <h2 className="g-tarjeta__titulo">Descargar comprobantes</h2>
      <p className="clientes-nota">XML, CDR y un resumen CSV para la auditoría de la empresa.</p>
      <div className="clientes-campos">
        <Campo etiqueta="Rango">
          <select name="rango" value={rango} onChange={(e) => setRango(e.target.value as Rango)}>
            <option value="dia">Día</option>
            <option value="semana">Semana</option>
            <option value="mes">Mes</option>
          </select>
        </Campo>
        <Campo etiqueta="Fecha">
          <input type="date" name="fecha" value={fecha} onChange={(e) => setFecha(e.target.value)} />
        </Campo>
      </div>
      <div role="status">{aviso !== undefined && <p>{aviso}</p>}</div>
      {error !== undefined && (
        <p role="alert" className="g-campo__error">
          {error}
        </p>
      )}
      <div className="clientes-botones">
        <Boton type="submit" disabled={pendiente}>
          Descargar zip
        </Boton>
      </div>
    </form>
  );
}

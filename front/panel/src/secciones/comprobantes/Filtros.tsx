import { Boton, Campo } from '@grifo/compartido/ui';
import { useState } from 'react';
import { etiqueta } from '../../componentes/texto';
import { ESTADOS, TIPOS } from './filtrosDeUrl';
import type { FiltrosDeLista } from './filtrosDeUrl';

type FiltrosProps = {
  filtros: FiltrosDeLista;
  /** Aplica los filtros: la pantalla los escribe en la URL y la lista vuelve a la primera parte. */
  onCambiar: (cambio: Partial<FiltrosDeLista>) => void;
};

/**
 * Filtros de la lista dentro de `<search><form>` (GET: los valores viven en la URL). Nada se aplica al
 * cambiar un control: todo (fecha, estado, tipo y número) se aplica junto al enviar con «Filtrar».
 */
export function Filtros({ filtros, onCambiar }: FiltrosProps) {
  // Lo escrito se edita en local y se aplica al enviar; si la URL cambia por fuera (atrás/adelante)
  // se recoge ajustando el estado durante el render, sin efecto.
  const [borrador, setBorrador] = useState(filtros);
  const [deUrl, setDeUrl] = useState(filtros);
  if (!(Object.keys(filtros) as Array<keyof FiltrosDeLista>).every((campo) => deUrl[campo] === filtros[campo])) {
    setDeUrl(filtros);
    setBorrador(filtros);
  }
  const fijar = (cambio: Partial<FiltrosDeLista>) => setBorrador((previo) => ({ ...previo, ...cambio }));

  return (
    <search>
      <form
        className="g-tarjeta comprobantes-filtros"
        aria-label="Filtros de comprobantes"
        method="get"
        onSubmit={(evento) => {
          evento.preventDefault();
          // Sin fecha escrita queda la ya aplicada; el campo la muestra en vez de seguir vacío.
          const fecha = borrador.fecha || filtros.fecha;
          fijar({ fecha });
          onCambiar({
            fecha,
            estado: borrador.estado,
            tipo: borrador.tipo,
            numero: borrador.numero.trim(),
          });
        }}
      >
        <Campo etiqueta="Fecha">
          <input type="date" name="fecha" value={borrador.fecha} onChange={(e) => fijar({ fecha: e.target.value })} />
        </Campo>
        <Campo etiqueta="Estado en SUNAT">
          <select name="estado" value={borrador.estado} onChange={(e) => fijar({ estado: e.target.value })}>
            <option value="">Todos</option>
            {ESTADOS.map((estado) => (
              <option key={estado} value={estado}>
                {etiqueta(estado)}
              </option>
            ))}
          </select>
        </Campo>
        <Campo etiqueta="Tipo">
          <select name="tipo" value={borrador.tipo} onChange={(e) => fijar({ tipo: e.target.value })}>
            <option value="">Todos</option>
            {TIPOS.map((tipo) => (
              <option key={tipo.codigo} value={tipo.codigo}>
                {tipo.nombre}
              </option>
            ))}
          </select>
        </Campo>
        <div className="comprobantes-filtros__numero">
          <Campo etiqueta="Buscar por número">
            <input
              type="search"
              name="numero"
              value={borrador.numero}
              onChange={(e) => fijar({ numero: e.target.value })}
              placeholder="B001-412"
              autoComplete="off"
            />
          </Campo>
        </div>
        <Boton type="submit" variante="primario">
          Filtrar
        </Boton>
      </form>
    </search>
  );
}

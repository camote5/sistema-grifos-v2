import { Boton, Campo } from '@grifo/compartido/ui';
import { useState } from 'react';
import { etiqueta } from '../../componentes/texto';
import { ESTADOS, TIPOS } from './filtrosDeUrl';
import type { FiltrosDeLista } from './filtrosDeUrl';

type FiltrosProps = {
  filtros: FiltrosDeLista;
  /** Cambia un filtro: la pantalla lo escribe en la URL y la lista vuelve a la primera parte. */
  onCambiar: (cambio: Partial<FiltrosDeLista>) => void;
};

/**
 * Filtros de la lista dentro de `<search><form>` (GET: los valores viven en la URL). Fecha, estado y
 * tipo se aplican al cambiar; el número se aplica al enviar (Enter o «Buscar»).
 */
export function Filtros({ filtros, onCambiar }: FiltrosProps) {
  // El texto del número se edita en local y se aplica al enviar; si la URL cambia por fuera
  // (atrás/adelante) se recoge ajustando el estado durante el render, sin efecto.
  const [numero, setNumero] = useState(filtros.numero);
  const [numeroDeUrl, setNumeroDeUrl] = useState(filtros.numero);
  if (numeroDeUrl !== filtros.numero) {
    setNumeroDeUrl(filtros.numero);
    setNumero(filtros.numero);
  }

  return (
    <search>
      <form
        className="comprobantes-filtros"
        aria-label="Filtros de comprobantes"
        method="get"
        onSubmit={(evento) => {
          evento.preventDefault();
          onCambiar({ numero: numero.trim() });
        }}
      >
        <Campo etiqueta="Fecha">
          <input type="date" name="fecha" value={filtros.fecha} onChange={(e) => e.target.value && onCambiar({ fecha: e.target.value })} />
        </Campo>
        <Campo etiqueta="Estado">
          <select name="estado" value={filtros.estado} onChange={(e) => onCambiar({ estado: e.target.value })}>
            <option value="">Todos</option>
            {ESTADOS.map((estado) => (
              <option key={estado} value={estado}>
                {etiqueta(estado)}
              </option>
            ))}
          </select>
        </Campo>
        <Campo etiqueta="Tipo">
          <select name="tipo" value={filtros.tipo} onChange={(e) => onCambiar({ tipo: e.target.value })}>
            <option value="">Todos</option>
            {TIPOS.map((tipo) => (
              <option key={tipo.codigo} value={tipo.codigo}>
                {tipo.nombre}
              </option>
            ))}
          </select>
        </Campo>
        <Campo etiqueta="Número" ayuda="Busca un comprobante en cualquier fecha, p. ej. F001-312">
          <input type="search" name="numero" value={numero} onChange={(e) => setNumero(e.target.value)} autoComplete="off" />
        </Campo>
        <Boton type="submit" variante="primario">
          Buscar
        </Boton>
      </form>
    </search>
  );
}

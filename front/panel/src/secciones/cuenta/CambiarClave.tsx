import { ErrorDeApi, exigir } from '@grifo/compartido/api';
import { useSesion } from '@grifo/compartido/sesion';
import { Boton, Campo } from '@grifo/compartido/ui';
import { useMutation } from '@tanstack/react-query';
import { useRef, useState } from 'react';
import type { SyntheticEvent } from 'react';
import { useNavigate } from 'react-router';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { clienteApi } from '../../consultas/cliente';
import './cuenta.css';

const MINIMO = 8;
const MAXIMO = 72;
export const AVISO_DE_CAMBIO = 'Tu contraseña cambió. Ingresa con la nueva.';

type Errores = { actual?: string; nueva?: string; repetida?: string };

/** Cambiar la contraseña propia. Al terminar, la sesión de este navegador se cierra (frontend.md §6). */
export function CambiarClave() {
  const { salir } = useSesion();
  const navegar = useNavigate();
  const [errores, setErrores] = useState<Errores>({});
  const campoActual = useRef<HTMLInputElement>(null);
  const campoNueva = useRef<HTMLInputElement>(null);
  const campoRepetida = useRef<HTMLInputElement>(null);

  const cambiar = useMutation({
    mutationFn: async (clave: { actual: string; nueva: string }) =>
      exigir(await clienteApi().POST('/api/v1/auth/clave', { body: clave })),
    onSuccess: async () => {
      // El servidor invalida la sesión en la siguiente renovación: se cierra ya y se vuelve al ingreso.
      await salir(AVISO_DE_CAMBIO).catch(() => undefined);
      navegar('/ingreso', { replace: true });
    },
    onError: (fallo) => {
      const detalle = fallo instanceof ErrorDeApi ? fallo.detalle : 'No se pudo cambiar la contraseña; inténtalo de nuevo';
      // La API responde 422 tanto por la actual («no es correcta») como por la nueva («distinta de la actual»).
      if (fallo instanceof ErrorDeApi && fallo.estado === 422 && /nueva/i.test(detalle)) {
        setErrores({ nueva: detalle });
        campoNueva.current?.focus();
        return;
      }
      setErrores({ actual: detalle });
      campoActual.current?.focus();
    },
  });

  function enviar(evento: SyntheticEvent<HTMLFormElement>) {
    evento.preventDefault();
    if (cambiar.isPending) return;
    const datos = new FormData(evento.currentTarget);
    const actual = String(datos.get('actual') ?? '');
    const nueva = String(datos.get('nueva') ?? '');
    const repetida = String(datos.get('repetida') ?? '');
    // Se valida todo antes de enviar y el foco va al primer campo con error.
    const encontrados: Errores = {
      ...(actual === '' && { actual: 'Escribe tu contraseña actual' }),
      ...(nueva !== '' && nueva.trim() === '' && { nueva: 'La contraseña nueva no puede ser solo espacios' }),
      ...(nueva.trim() !== '' && (nueva.length < MINIMO || nueva.length > MAXIMO) && {
        nueva: `La contraseña nueva debe tener de ${MINIMO} a ${MAXIMO} caracteres`,
      }),
      ...(nueva !== repetida && { repetida: 'Las contraseñas nuevas no coinciden' }),
    };
    setErrores(encontrados);
    if (encontrados.actual) return void campoActual.current?.focus();
    if (encontrados.nueva) return void campoNueva.current?.focus();
    if (encontrados.repetida) return void campoRepetida.current?.focus();
    cambiar.mutate({ actual, nueva });
  }

  return (
    <div className="cuenta">
      <CabeceraDePagina titulo="Cambiar contraseña" subtitulo="Al guardarla, tendrás que ingresar de nuevo con la contraseña nueva." />
      <form className="g-tarjeta cuenta-clave" aria-label="Cambiar contraseña" noValidate onSubmit={enviar}>
        <Campo etiqueta="Contraseña actual" {...(errores.actual !== undefined && { error: errores.actual })}>
          <input ref={campoActual} name="actual" type="password" autoComplete="current-password" />
        </Campo>
        <Campo etiqueta="Contraseña nueva" ayuda={`De ${MINIMO} a ${MAXIMO} caracteres.`} {...(errores.nueva !== undefined && { error: errores.nueva })}>
          <input ref={campoNueva} name="nueva" type="password" autoComplete="new-password" minLength={MINIMO} maxLength={MAXIMO} />
        </Campo>
        <Campo etiqueta="Repite la contraseña nueva" {...(errores.repetida !== undefined && { error: errores.repetida })}>
          <input ref={campoRepetida} name="repetida" type="password" autoComplete="new-password" minLength={MINIMO} maxLength={MAXIMO} />
        </Campo>
        <Boton type="submit" variante="primario" disabled={cambiar.isPending}>
          Cambiar contraseña
        </Boton>
      </form>
    </div>
  );
}

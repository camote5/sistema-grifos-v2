import { ErrorDeApi } from '@grifo/compartido/api';
import { useSesion } from '@grifo/compartido/sesion';
import { Boton, Campo } from '@grifo/compartido/ui';
import { useEffect, useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { Navigate, useSearchParams } from 'react-router';

/**
 * Solo se vuelve a rutas internas. Se rechaza todo lo que lleve "\\", espacios o caracteres de control
 * (los navegadores tratan "\\" como "/", así que "/\\evil.com" apuntaría a otro sitio) y lo demás se resuelve
 * contra el origen: debe seguir siendo el mismo. "%5C" no hace falta decodificarlo: la URL lo deja
 * como texto dentro de la ruta y nunca se interpreta como separador.
 */
export function destinoSeguro(siguiente: string | null): string {
  if (siguiente === null || !siguiente.startsWith('/') || siguiente.includes('://') || tieneCaracterProhibido(siguiente)) {
    return '/';
  }
  const origen = window.location.origin;
  const url = new URL(siguiente, origen);
  // La URL colapsa "." y "..": "/.//evil.com" resuelve a la ruta "//evil.com", que sería otro sitio.
  if (url.origin !== origen || url.pathname.startsWith('//')) return '/';
  return url.pathname + url.search + url.hash;
}

/** Barra invertida, espacios y caracteres de control (código < 32 o 127). */
function tieneCaracterProhibido(texto: string): boolean {
  return [...texto].some((c) => {
    const codigo = c.charCodeAt(0);
    return c === '\\' || codigo <= 32 || codigo === 127 || c.trim() === '';
  });
}

export function Ingreso() {
  const { estado, iniciar } = useSesion();
  const [parametros] = useSearchParams();
  const [enviando, setEnviando] = useState(false);
  // Objeto nuevo en cada fallo: así el foco vuelve al usuario aunque el mensaje se repita.
  const [error, setError] = useState<{ texto: string } | null>(null);
  const campoUsuario = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (error !== null) campoUsuario.current?.focus();
  }, [error]);

  if (estado.tipo === 'activa') {
    return <Navigate to={destinoSeguro(parametros.get('siguiente'))} replace />;
  }

  const aviso = estado.tipo === 'anonima' ? estado.aviso : undefined;

  async function alEnviar(evento: FormEvent<HTMLFormElement>) {
    evento.preventDefault();
    const datos = new FormData(evento.currentTarget);
    setEnviando(true);
    setError(null);
    try {
      await iniciar(String(datos.get('usuario') ?? ''), String(datos.get('clave') ?? ''));
    } catch (causa) {
      setError({ texto: causa instanceof ErrorDeApi ? causa.detalle : 'No se pudo conectar; inténtalo de nuevo' });
    } finally {
      setEnviando(false);
    }
  }

  return (
    <main className="panel-ingreso">
      <h1>GRIFO</h1>
      <form onSubmit={(e) => void alEnviar(e)} aria-labelledby="titulo-ingreso">
        <h2 id="titulo-ingreso">Ingresar al panel</h2>
        {/* Se deshabilita mientras se restaura la sesión o se envía: sin parpadeos ni envíos dobles. */}
        <fieldset disabled={estado.tipo === 'cargando' || enviando} className="panel-ingreso__campos">
          {error === null && aviso !== undefined && <p role="status">{aviso}</p>}
          <Campo etiqueta="Usuario" {...(error !== null && { error: error.texto })}>
            <input
              ref={campoUsuario}
              name="usuario"
              type="text"
              autoComplete="username"
              autoCapitalize="none"
              autoCorrect="off"
              spellCheck={false}
              required
            />
          </Campo>
          <Campo etiqueta="Contraseña">
            <input name="clave" type="password" autoComplete="current-password" required />
          </Campo>
          <Boton type="submit" variante="primario">
            Ingresar
          </Boton>
        </fieldset>
      </form>
    </main>
  );
}

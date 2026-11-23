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

/** Como `destinoSeguro`, pero `null` si no hay destino o no es una ruta interna segura (para `?volver=`). */
export function volverSeguro(volver: string | null): string | null {
  if (volver === null) return null;
  const destino = destinoSeguro(volver);
  return destino === '/' && volver !== '/' ? null : destino;
}

/** Barra invertida, espacios y caracteres de control (código < 32 o 127). */
function tieneCaracterProhibido(texto: string): boolean {
  return [...texto].some((c) => {
    const codigo = c.charCodeAt(0);
    return c === '\\' || codigo <= 32 || codigo === 127 || c.trim() === '';
  });
}

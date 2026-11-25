/*
 * Una sola marca («1») en sessionStorage mientras una venta puede estar registrada sin que la terminal lo sepa: si
 * se recarga la página, el uuid (solo en memoria) se pierde y la marca avisa al operador que revise las últimas ventas
 * antes de cobrar de nuevo. Nunca se guarda el uuid, ni montos, ni documentos, ni placas. Si el navegador no deja
 * usar sessionStorage, todo sigue funcionando sin la marca.
 */
const CLAVE = 'grifo-venta-pendiente';

export function marcarVentaPendiente(): void {
  try {
    sessionStorage.setItem(CLAVE, '1');
  } catch {
    /* sin almacenamiento: solo se pierde el aviso tras recargar */
  }
}

export function olvidarVentaPendiente(): void {
  try {
    sessionStorage.removeItem(CLAVE);
  } catch {
    /* ídem */
  }
}

export function hayVentaPendienteDeRecarga(): boolean {
  try {
    return sessionStorage.getItem(CLAVE) === '1';
  } catch {
    return false;
  }
}

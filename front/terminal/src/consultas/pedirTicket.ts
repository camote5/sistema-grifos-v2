import { exigir } from '@grifo/compartido/api';
import { clienteApi } from './cliente';

/** El ticket de un solo uso para abrir la conexión en vivo (`EnVivoProvider`); lo pide con el token de la sesión. */
export async function pedirTicket(): Promise<string> {
  const datos = exigir(await clienteApi().POST('/api/v1/auth/eventos/ticket'));
  if (!datos.ticket) throw new Error('La API no entregó el ticket de avisos en vivo');
  return datos.ticket;
}

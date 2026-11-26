import { claves, exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useQuery } from '@tanstack/react-query';
import { clienteApi } from './cliente';

export type CombustibleDelCatalogo = components['schemas']['CombustibleResponse'];

/** Los combustibles que se pueden vender, con `habilitado` y el producto que ya lo usa. Se renueva tras cada cambio de productos. */
export function useCatalogoDeCombustibles() {
  return useQuery({
    queryKey: claves.productos.catalogo(),
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/combustibles/catalogo')),
  });
}

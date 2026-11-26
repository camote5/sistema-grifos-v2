import { ErrorDeApi, claves, exigir } from '@grifo/compartido/api';
import type { FiltrosProductos, components } from '@grifo/compartido/api';
import { useEnVivo, useIntervaloDeRespaldo } from '@grifo/compartido/en-vivo';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { clienteApi } from './cliente';
import { comoDecimalDeApi } from './envio';

export type Producto = components['schemas']['ProductoResponse'];
export type PrecioHistorico = components['schemas']['PrecioResponse'];
export type PrecioDeEstacion = components['schemas']['PrecioPorEstacionResponse'];

/** Con el aviso `precio` de otro administrador (o de otro panel) se vuelven a pedir los productos y sus precios. */
function usarAvisoDePrecio() {
  useEnVivo({ precio: [claves.productos.todo()] }, { cadaMs: 5000 });
}

/** Combustibles y productos de tienda, todos (activos o no) o de un tipo. */
export function useProductos(filtros: FiltrosProductos) {
  const consulta = useQuery({
    queryKey: claves.productos.lista(filtros),
    queryFn: async () =>
      exigir(
        await clienteApi().GET('/api/v1/productos', {
          params: { query: { ...(filtros.tipo !== undefined && { tipo: filtros.tipo }), soloActivos: filtros.soloActivos ?? false } },
        }),
      ),
    refetchInterval: useIntervaloDeRespaldo(),
  });
  usarAvisoDePrecio();
  return consulta;
}

/** Un producto. Un 4xx (por ejemplo un 404) no se reintenta. */
export function useProducto(id: number) {
  const consulta = useQuery({
    queryKey: claves.productos.uno(id),
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/productos/{id}', { params: { path: { id } } })),
    retry: (intentos, error) => !(error instanceof ErrorDeApi && error.estado < 500) && intentos < 1,
  });
  usarAvisoDePrecio();
  return consulta;
}

/** Historial de precios: el vigente y los anteriores. */
export function usePrecios(id: number) {
  return useQuery({
    queryKey: claves.productos.precios(id),
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/productos/{id}/precios', { params: { path: { id } } })),
  });
}

/** El precio que cobra cada estación (solo lectura): el suyo, o el de toda la empresa si no tiene propio. */
export function usePreciosPorEstacion(id: number) {
  const consulta = useQuery({
    queryKey: claves.productos.preciosPorEstacion(id),
    queryFn: async () =>
      exigir(await clienteApi().GET('/api/v1/productos/{id}/precios-por-estacion', { params: { path: { id } } })),
    retry: (intentos, error) => !(error instanceof ErrorDeApi && error.estado < 500) && intentos < 1,
  });
  usarAvisoDePrecio();
  return consulta;
}

/**
 * Una acción de escritura. Con éxito o con error se vuelven a pedir los productos (otro administrador pudo
 * cambiar lo mismo a la vez; un 409 se muestra tal cual), los tanques (llevan el nombre del combustible)
 * y el monitoreo (el Resumen muestra precios y niveles).
 */
function useAccion<V, R>(accion: (valor: V) => Promise<R>) {
  const cliente = useQueryClient();
  return useMutation({
    mutationFn: accion,
    onSettled: () => {
      void cliente.invalidateQueries({ queryKey: claves.productos.todo() });
      void cliente.invalidateQueries({ queryKey: claves.tanques.todo() });
      void cliente.invalidateQueries({ queryKey: claves.monitoreo.estaciones() });
    },
  });
}

/** De tienda: código, nombre y unidad. Un combustible solo lleva `combustible`: la clave del catálogo. */
export type ProductoNuevo = {
  tipo: string;
  codigo?: string;
  nombre?: string;
  unidad?: string;
  /** Texto decimal, opcional: se puede fijar después. */
  precio?: string;
  combustible?: string;
};

/** `combustible` enlaza un combustible sin clave con el catálogo (`nombre` es el actual, la API no lo cambia). */
export type ProductoCorregido = {
  id: number;
  nombre: string;
  activo: boolean;
  codigo?: string;
  unidad?: string;
  combustible?: string;
};

export function useAccionesDeProductos() {
  return {
    crear: useAccion(async (v: ProductoNuevo) =>
      exigir(
        await clienteApi().POST('/api/v1/productos', {
          body: {
            tipo: v.tipo,
            ...(v.codigo !== undefined && { codigo: v.codigo }),
            ...(v.nombre !== undefined && { nombre: v.nombre }),
            ...(v.unidad !== undefined && { unidad: v.unidad }),
            ...(v.precio !== undefined && { precio: comoDecimalDeApi(v.precio) }),
            ...(v.combustible !== undefined && { combustible: v.combustible }),
          },
        }),
      ),
    ),
    actualizar: useAccion(async (v: ProductoCorregido) =>
      exigir(
        await clienteApi().PUT('/api/v1/productos/{id}', {
          params: { path: { id: v.id } },
          body: {
            nombre: v.nombre,
            activo: v.activo,
            ...(v.combustible !== undefined && { combustible: v.combustible }),
            ...(v.codigo !== undefined && { codigo: v.codigo }),
            ...(v.unidad !== undefined && { unidad: v.unidad }),
          },
        }),
      ),
    ),
    eliminar: useAccion(async (id: number) =>
      exigir(await clienteApi().DELETE('/api/v1/productos/{id}', { params: { path: { id } } })),
    ),
    /** `precio` es texto decimal (`"16.90"`), nunca un número de JavaScript. */
    cambiarPrecio: useAccion(async (v: { id: number; precio: string }) =>
      exigir(
        await clienteApi().PUT('/api/v1/productos/{id}/precio', {
          params: { path: { id: v.id } },
          body: { precio: comoDecimalDeApi(v.precio) },
        }),
      ),
    ),
  };
}

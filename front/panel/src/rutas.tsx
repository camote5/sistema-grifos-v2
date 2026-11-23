import { useSesion } from '@grifo/compartido/sesion';
import { Navigate, useLocation } from 'react-router';
import type { RouteObject } from 'react-router';
import { Marco } from './componentes/Marco';

/** Las pantallas con sesión: sin sesión lleva al ingreso y recuerda a dónde volver. */
function Protegida() {
  const { estado } = useSesion();
  const ubicacion = useLocation();
  if (estado.tipo === 'cargando') {
    // Sin redirigir todavía: la sesión se está restaurando y evitamos el parpadeo del ingreso.
    return <p role="status" aria-busy="true" className="panel-cargando">Cargando…</p>;
  }
  if (estado.tipo === 'anonima') {
    const siguiente = encodeURIComponent(ubicacion.pathname + ubicacion.search);
    return <Navigate to={`/ingreso?siguiente=${siguiente}`} replace />;
  }
  return <Marco />;
}

/** Cada sección se carga en su propio fragmento (`lazy`). Función, no constante, para que las pruebas usen un enrutador de memoria. */
export function crearRutas(): RouteObject[] {
  return [
    {
      path: '/ingreso',
      lazy: async () => ({ Component: (await import('./secciones/ingreso/Ingreso')).Ingreso }),
    },
    {
      element: <Protegida />,
      children: [
        {
          path: '/',
          lazy: async () => ({ Component: (await import('./secciones/resumen/Resumen')).Resumen }),
        },
        {
          path: '/cajas',
          lazy: async () => ({ Component: (await import('./secciones/cajas/Cajas')).Cajas }),
        },
        {
          path: '/cajas/:id',
          lazy: async () => ({ Component: (await import('./secciones/cajas/Caja')).Caja }),
        },
        {
          path: '/islas',
          lazy: async () => ({ Component: (await import('./secciones/islas/Islas')).Islas }),
        },
        {
          path: '/tanques',
          lazy: async () => ({ Component: (await import('./secciones/tanques/Tanques')).Tanques }),
        },
        {
          path: '/tanques/nuevo',
          lazy: async () => ({ Component: (await import('./secciones/tanques/FormularioTanque')).FormularioTanque }),
        },
        {
          path: '/tanques/:id',
          lazy: async () => ({ Component: (await import('./secciones/tanques/FormularioTanque')).FormularioTanque }),
        },
        {
          path: '/combustibles',
          lazy: async () => ({ Component: (await import('./secciones/combustibles/Combustibles')).Combustibles }),
        },
        {
          path: '/combustibles/nuevo',
          lazy: async () => ({ Component: (await import('./secciones/combustibles/NuevoProducto')).NuevoProducto }),
        },
        {
          path: '/combustibles/:id',
          lazy: async () => ({ Component: (await import('./secciones/combustibles/DetalleProducto')).DetalleProducto }),
        },
        {
          path: '/reportes',
          lazy: async () => ({ Component: (await import('./secciones/reportes/Reportes')).Reportes }),
        },
        {
          path: '/personal',
          lazy: async () => ({ Component: (await import('./secciones/personal/Personal')).Personal }),
        },
        {
          path: '/personal/trabajadores/nuevo',
          lazy: async () => ({ Component: (await import('./secciones/personal/FormularioTrabajador')).FormularioTrabajador }),
        },
        {
          path: '/personal/trabajadores/:id',
          lazy: async () => ({ Component: (await import('./secciones/personal/FormularioTrabajador')).FormularioTrabajador }),
        },
        {
          path: '/personal/trabajadores/:id/ficha',
          lazy: async () => ({ Component: (await import('./secciones/personal/Ficha')).Ficha }),
        },
        {
          path: '/personal/cuentas/nueva',
          lazy: async () => ({ Component: (await import('./secciones/personal/FormularioCuenta')).FormularioCuenta }),
        },
        {
          path: '/personal/cuentas/:id',
          lazy: async () => ({ Component: (await import('./secciones/personal/FormularioCuenta')).FormularioCuenta }),
        },
        {
          path: '/programacion',
          lazy: async () => ({ Component: (await import('./secciones/programacion/Programacion')).Programacion }),
        },
        {
          path: '/anomalias',
          lazy: async () => ({ Component: (await import('./secciones/anomalias/Anomalias')).Anomalias }),
        },
        {
          path: '/asistente',
          lazy: async () => ({ Component: (await import('./secciones/asistente/Asistente')).Asistente }),
        },
        {
          path: '/cuenta/clave',
          lazy: async () => ({ Component: (await import('./secciones/cuenta/CambiarClave')).CambiarClave }),
        },
        {
          path: '/terminales',
          lazy: async () => ({ Component: (await import('./secciones/terminales/Terminales')).Terminales }),
        },
        {
          path: '/terminales/:id',
          lazy: async () => ({ Component: (await import('./secciones/terminales/Terminal')).Terminal }),
        },
        {
          path: '/solicitudes',
          lazy: async () => ({ Component: (await import('./secciones/solicitudes/Solicitudes')).Solicitudes }),
        },
        {
          path: '/estaciones',
          lazy: async () => ({ Component: (await import('./secciones/estaciones/Estaciones')).Estaciones }),
        },
        {
          path: '/estaciones/nueva',
          lazy: async () => ({ Component: (await import('./secciones/estaciones/FormularioEstacion')).FormularioEstacion }),
        },
        {
          path: '/estaciones/:id',
          lazy: async () => ({ Component: (await import('./secciones/estaciones/FormularioEstacion')).FormularioEstacion }),
        },
        {
          path: '/empresa',
          lazy: async () => ({ Component: (await import('./secciones/empresa/Empresa')).Empresa }),
        },
        {
          path: '/historial',
          lazy: async () => ({ Component: (await import('./secciones/historial/Historial')).Historial }),
        },
        {
          path: '/clientes',
          lazy: async () => ({ Component: (await import('./secciones/clientes/Clientes')).Clientes }),
        },
        {
          path: '/clientes/nuevo',
          lazy: async () => ({ Component: (await import('./secciones/clientes/FormularioCliente')).FormularioCliente }),
        },
        {
          path: '/clientes/:id/credito',
          lazy: async () => ({ Component: (await import('./secciones/clientes/LineaDeCredito')).LineaDeCredito }),
        },
        {
          path: '/clientes/:id',
          lazy: async () => ({ Component: (await import('./secciones/clientes/FormularioCliente')).FormularioCliente }),
        },
        {
          path: '/comprobantes',
          lazy: async () => ({
            Component: (await import('./secciones/comprobantes/Comprobantes')).Comprobantes,
          }),
        },
      ],
    },
  ];
}

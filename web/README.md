# web/ — Terminal de playa y panel administrativo (Django, v2)

Responsable: **Fabian Quispe** (Web)

Python 3.14 · Django 6.1 · sin base de datos propia

Dos interfaces en un mismo proyecto, en español y siguiendo el prototipo **Sistema-grifos**:

- **Terminal de playa** (`/playa/`): el operador abre su caja, vende (combustible, monto en soles
  o galones, pago, boleta o factura), imprime el ticket con QR y al final entrega su caja.
- **Panel** (`/panel/`): el administrador y el dueño ven la estación en vivo, cambian precios,
  cierran cajas, anulan comprobantes, ven reportes y gestionan personal, clientes, terminales y
  estaciones.

Es un cliente de la API de `api/`: las reglas del negocio viven allá.

## Levantarlo

La API debe estar corriendo (por defecto en `http://localhost:8081`).

```bash
cd web
python3 -m venv .venv && source .venv/bin/activate   # Windows: .venv\Scripts\activate
pip install -r requirements.txt
cp .env.example .env
python manage.py runserver 8001                       # http://localhost:8001
```

`/salud/` responde `{"estado": "OK", "api": "OK"}` si el panel alcanza a la API.

## Cómo entra cada uno

| Quién | Dónde | Cómo |
|---|---|---|
| Administrador | Cualquier navegador | Usuario y contraseña → Panel |
| Dueño | Cualquier navegador (o la app) | Usuario y contraseña → Panel (sin cierres ni anulaciones) |
| Operador | Solo una **terminal activada** | Usuario y contraseña → Terminal de playa |

**Activar una terminal:** en *Terminales* el administrador registra el equipo y genera su código
(vence en 15 minutos). En el navegador de ese equipo entra como administrador, va a *Activar
este equipo* y escribe el código. El navegador guarda la credencial en una cookie firmada y
HttpOnly; desde entonces los operadores pueden entrar ahí.

## Estructura

```
acceso/         inicio y cierre de sesión, terminal del navegador, cambio de contraseña
playa/          terminal de ventas: pantalla, venta, ticket con QR, apertura y entrega de caja
tablero/        resumen en vivo, cajas, comprobantes, reportes (con CSV)
inventario/     islas, tanques y combustibles de la estación elegida
personal/       trabajadores y cuentas de acceso
configuracion/  estaciones (con bloqueo), terminales, clientes y empresa emisora
plantillas/     panel_base.html (menú lateral), base.html y una carpeta por app
estaticos/      grifo.css y js/ (terminal.js, panel.js)
```

## Pruebas

```bash
python manage.py check && python manage.py test
```

88 pruebas con `SimpleTestCase`: la API se simula (`acceso/simulacion.py`), así que no hace falta
ni la API ni una base de datos.

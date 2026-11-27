"""Una sede de ejemplo para las pruebas del árbol de conocimiento: lo que responde la API en /islas, /tanques y su stock."""
import httpx


def manguera(id_, numero, isla, tanque, producto, ramal, activo=True) -> dict:
    return {"id": id_, "numero": numero, "activo": activo, "tanqueId": 1, "tanqueCodigo": tanque, "productoId": 1,
            "productoCodigo": "002", "productoNombre": producto, "codigo": f"M-{numero}-{isla}", "ramalId": id_,
            "ramalCodigo": ramal}


def ramal(id_, codigo, tanque, producto, manguera_=None, activo=True) -> dict:
    return {"id": id_, "codigo": codigo, "numero": int(codigo.rsplit("-", 1)[1]), "tanqueId": 1, "tanqueCodigo": tanque,
            "productoId": 1, "productoNombre": producto, "activo": activo, "mangueraId": 1 if manguera_ else None,
            "mangueraCodigo": manguera_}


ISLAS = [
    {"id": 1, "estacionId": 1, "estacionCodigo": "E01", "codigo": "I-01", "nombre": "Isla 1", "activo": True, "numero": 1,
     "surtidores": [
         {"id": 1, "codigo": "S1-I1", "activo": True, "numero": 1, "mangueras": [
             manguera(1, 1, 1, "T-REG", "Gasohol Regular", "R-R-1"),
             manguera(2, 2, 1, "T-PRE", "Gasohol Premium", "P-R-1")]},
         {"id": 2, "codigo": "S2-I1", "activo": True, "numero": 2, "mangueras": [
             manguera(3, 7, 1, "T-REG", "Gasohol Regular", "R-R-2")]}]},
    {"id": 2, "estacionId": 1, "estacionCodigo": "E01", "codigo": "I-02", "nombre": "Isla 2", "activo": True, "numero": 2,
     "surtidores": [{"id": 3, "codigo": "S1-I2", "activo": True, "numero": 1, "mangueras": []}]},
]
TANQUES = [
    {"id": 1, "estacionId": 1, "estacionCodigo": "E01", "codigo": "T-REG", "productoId": 1, "productoCodigo": "002",
     "productoNombre": "Gasohol Regular", "capacidadGal": 6000, "nivelMinimoGal": 1500, "nivelCriticoGal": 600,
     "activo": True, "unidad": "GAL",
     "ramales": [ramal(1, "R-R-1", "T-REG", "Gasohol Regular", "M-1-1"),
                 ramal(2, "R-R-2", "T-REG", "Gasohol Regular", "M-7-1"),
                 ramal(3, "R-R-3", "T-REG", "Gasohol Regular")]},
    {"id": 2, "estacionId": 1, "estacionCodigo": "E01", "codigo": "T-PRE", "productoId": 2, "productoCodigo": "003",
     "productoNombre": "Gasohol Premium", "capacidadGal": 4000, "nivelMinimoGal": 1000, "nivelCriticoGal": 400,
     "activo": True, "unidad": "GAL", "ramales": [ramal(4, "P-R-1", "T-PRE", "Gasohol Premium", "M-2-1")]},
]
STOCK = [
    {"tanqueId": 1, "estacionId": 1, "tanque": "T-REG", "producto": "Gasohol Regular", "activo": True,
     "capacidadGal": 6000, "recibidoGal": 5000, "despachadoGal": 3819.75, "stockGal": 1180.25,
     "espacioLibreGal": 4819.75, "porcentaje": 19.7, "nivel": "BAJO", "unidad": "GAL"},
    {"tanqueId": 2, "estacionId": 1, "tanque": "T-PRE", "producto": "Gasohol Premium", "activo": True,
     "capacidadGal": 4000, "recibidoGal": 3000, "despachadoGal": 500, "stockGal": 2500, "espacioLibreGal": 1500,
     "porcentaje": 62.5, "nivel": "NORMAL", "unidad": "GAL"},
]


def api(islas=None, tanques=None, stock=None, rol: str = "DUENO") -> httpx.MockTransport:
    datos = {"/api/v1/islas": ISLAS if islas is None else islas, "/api/v1/tanques": TANQUES if tanques is None else tanques,
             "/api/v1/tanques/stock": STOCK if stock is None else stock}

    def responder(peticion: httpx.Request) -> httpx.Response:
        if peticion.url.path == "/api/v1/auth/yo":
            return httpx.Response(200, json={"rol": rol})
        if peticion.url.path in datos:
            return httpx.Response(200, json=datos[peticion.url.path])
        return httpx.Response(404, json={"detail": "no simulado"})
    return httpx.MockTransport(responder)

"""
El árbol de conocimiento del equipamiento de una sede (docs/v2/backend.md 4.12 y 4.13):

    estación ─┬─ isla ── surtidor ── manguera ──(conectada a)──┐
              └─ tanque ── ramal ◄─────────────────────────────┘

Se arma con el token de quien pregunta, desde la API. Se consulta por partes: «vecindad» devuelve una sola pieza con su
camino, lo que contiene y las reglas de su tipo, nunca el árbol entero (las peticiones al modelo deben ser pequeñas).
Buscar una pieza que no existe devuelve None: nunca otra parecida.
"""
import re
import unicodedata
from dataclasses import dataclass, field

from . import formato
from .api_grifo import ClienteGrifo


@dataclass
class Nodo:
    tipo: str      # estacion, isla, surtidor, manguera, ramal o tanque
    codigo: str
    datos: dict
    padre: "Nodo | None" = None
    hijos: list["Nodo"] = field(default_factory=list)

    def agregar(self, tipo: str, codigo: str, datos: dict) -> "Nodo":
        hijo = Nodo(tipo, codigo, datos, self)
        self.hijos.append(hijo)
        return hijo

    def recorrer(self):
        yield self
        for hijo in self.hijos:
            yield from hijo.recorrer()


NOMBRES = {"estacion": "Estación", "isla": "Isla", "surtidor": "Surtidor", "manguera": "Manguera", "ramal": "Ramal",
           "tanque": "Tanque"}

# Las mismas reglas que hace cumplir la API (4.1 y 4.13). Las del surtidor se completan con su bloque de números.
REGLAS: dict[str, list[str]] = {
    "estacion": ["Cada isla tiene dos terminales: la isla n tiene las terminales 2n−1 y 2n.",
                 "Los códigos no cambian ni se reutilizan."],
    "isla": ["Admite hasta 9 surtidores.", "Sus terminales solo venden por las mangueras de esta isla."],
    "surtidor": ["Admite hasta 6 mangueras.",
                 "Es una posición, no un equipo: si se cambia el surtidor, el nuevo conserva el código."],
    "manguera": ["Vende el combustible del tanque de su ramal, al precio vigente de la sede.",
                 "Se puede reconectar a otro ramal libre; las ventas pasadas conservan el tanque que tenían."],
    "ramal": ["Alimenta una sola manguera activa a la vez.",
              "Su número es correlativo por combustible en la estación y no se reutiliza si el ramal se retira."],
    "tanque": ["Admite de 1 a 12 ramales.",
               "Su stock teórico es lo recibido menos lo despachado; la venta no se bloquea por stock."],
}


def armar_todas(cliente: ClienteGrifo) -> list[Nodo]:
    """
    Un árbol por estación, con lo que la API devuelve ahora. En una celda hay una sola; una API con varias estaciones
    repite los códigos (cada una tiene su I-01 y su M-1-1), así que nunca se mezclan en un mismo árbol.
    """
    islas = cliente.get("/api/v1/islas")
    tanques = cliente.get("/api/v1/tanques")
    stock = {s["tanqueId"]: s for s in cliente.get("/api/v1/tanques/stock")}
    codigos = list(dict.fromkeys(x.get("estacionCodigo") or "sede" for x in [*islas, *tanques])) or ["sede"]
    return [_armar(codigo, [i for i in islas if (i.get("estacionCodigo") or "sede") == codigo],
                   [t for t in tanques if (t.get("estacionCodigo") or "sede") == codigo], stock) for codigo in codigos]


def armar(cliente: ClienteGrifo) -> Nodo:
    """El árbol de la sede (el de la primera estación, si la API tuviera varias: ver armar_todas)."""
    return armar_todas(cliente)[0]


def _armar(codigo: str, islas: list[dict], tanques: list[dict], stock: dict) -> Nodo:
    raiz = Nodo("estacion", codigo, {})
    for isla in islas:
        nodo_isla = raiz.agregar("isla", isla["codigo"], {"numero": isla.get("numero"), "activo": isla["activo"]})
        for surtidor in isla.get("surtidores", []):
            nodo_surtidor = nodo_isla.agregar("surtidor", surtidor["codigo"],
                                              {"numero": surtidor.get("numero"), "activo": surtidor["activo"]})
            for m in surtidor.get("mangueras", []):
                nodo_surtidor.agregar("manguera", m["codigo"], {
                    "numero": m["numero"], "activo": m["activo"], "combustible": m["productoNombre"],
                    "ramal": m.get("ramalCodigo") or "sin ramal", "tanque": m.get("tanqueCodigo") or "sin tanque"})
    for tanque in tanques:
        nodo_tanque = raiz.agregar("tanque", tanque["codigo"], {
            "activo": tanque["activo"], "combustible": tanque["productoNombre"], "unidad": tanque.get("unidad"),
            "minimo": tanque.get("nivelMinimoGal"), "critico": tanque.get("nivelCriticoGal"),
            "stock": stock.get(tanque["id"])})
        for r in tanque.get("ramales", []):
            nodo_tanque.agregar("ramal", r["codigo"], {"activo": r["activo"], "combustible": r["productoNombre"],
                                                        "manguera": r.get("mangueraCodigo")})
    return raiz


# ---------- buscar ----------

def _sin_tildes(texto: str) -> str:
    return "".join(c for c in unicodedata.normalize("NFD", texto) if unicodedata.category(c) != "Mn")


def _clave(texto: str) -> str:
    """«m 7-1» → «M-7-1»: mayúsculas y un solo guion donde haya espacios o guiones. Los números no se juntan."""
    return re.sub(r"[\s\-]+", "-", _sin_tildes(texto).strip().upper())


# Un código seguido de más números («M-1-1-2») no es ese código: no se recorta para que coincida.
CODIGO_EN_FRASE = re.compile(r"\b(M[\s\-]+\d+[\s\-]+\d+|S\s*\d+[\s\-]+I\s*\d+|[A-Z][\s\-]+R[\s\-]+\d+|I[\s\-]+\d+)\b"
                             r"(?!-\d)")
LA_SEDE = re.compile(r"^(?:TODA\s+)?(?:LA\s+|EL\s+)?(?:SEDE|ESTACION|PLAYA|GRIFO)$")
NO_ES_COMBUSTIBLE = {"TANQUE", "TANQUES", "DE", "DEL", "EL", "LA", "LOS", "LAS", "AL", "QUE", "CUAL"}
MANGUERA_DE_ISLA = re.compile(r"\bMANGUERA\s+(\d+)\s+(?:DE\s+)?(?:LA\s+)?ISLA\s+(\d+)\b")
SURTIDOR_DE_ISLA = re.compile(r"\bSURTIDOR\s+(\d+)\s+(?:DE\s+)?(?:LA\s+)?ISLA\s+(\d+)\b")
ISLA = re.compile(r"\bISLA\s+(\d+)\b")
ISLA_POR_CODIGO = re.compile(r"^I-0*(\d+)$")


def buscar(raiz: Nodo, elemento: str | None) -> Nodo | None:
    """La pieza nombrada, por su código o por su descripción. Sin elemento, la sede. Si no existe, None."""
    if elemento is None or not elemento.strip():
        return raiz
    nodos = list(raiz.recorrer())[1:]
    por_clave = {_clave(n.codigo): n for n in nodos}
    islas = {n.datos.get("numero"): n for n in nodos if n.tipo == "isla"}
    texto = _sin_tildes(elemento).upper()
    if LA_SEDE.match(re.sub(r"[^A-Z\s]", " ", texto).strip()):
        return raiz

    def por_codigo(escrito: str) -> Nodo | None:
        clave = _clave(escrito)
        if clave in por_clave:
            return por_clave[clave]
        if numero := ISLA_POR_CODIGO.match(clave):  # «I-1» es la isla I-01
            return islas.get(int(numero.group(1)))
        return por_clave.get(re.sub(r"^S-?(\d+)-I-?(\d+)$", r"S\1-I\2", clave))  # «S2 I1» es S2-I1

    if (nodo := por_codigo(elemento)) is not None:
        return nodo
    # Descripciones: mandan sobre un código suelto en la misma frase, y si no existen no se busca otra cosa.
    if m := MANGUERA_DE_ISLA.search(texto):
        return por_clave.get(f"M-{int(m.group(1))}-{int(m.group(2))}")
    if m := SURTIDOR_DE_ISLA.search(texto):
        return por_clave.get(f"S{int(m.group(1))}-I{int(m.group(2))}")
    if m := CODIGO_EN_FRASE.search(texto):
        return por_codigo(m.group(1))
    if m := ISLA.search(texto):
        return islas.get(int(m.group(1)))
    # El código de un tanque es libre: se busca cada palabra (o par de palabras) de la frase entre los tanques. Un
    # código que es una palabra común («DE», «GLP») solo vale si la frase dice «tanque».
    tanques = {_clave(n.codigo): n for n in nodos if n.tipo == "tanque"}
    palabras = re.findall(r"[A-Z0-9]+(?:-[A-Z0-9]+)*", texto)
    dice_tanque = "TANQUE" in palabras
    for candidato in [*palabras, *(f"{a}-{b}" for a, b in zip(palabras, palabras[1:]))]:
        if candidato in tanques and (dice_tanque or "-" in candidato or any(c.isdigit() for c in candidato)):
            return tanques[candidato]
    # «El tanque de Premium»: por su combustible, solo si hay un único tanque que lo tenga.
    con_ese = tanques_de(raiz, elemento)
    return con_ese[0] if len(con_ese) == 1 else None


def tanques_de(raiz: Nodo, elemento: str | None) -> list[Nodo]:
    """Los tanques del combustible nombrado en «el tanque de Premium» (vacío si la frase no habla de un tanque)."""
    palabras = re.findall(r"[A-Z0-9]+", _sin_tildes(elemento or "").upper())
    pedido = {p for p in palabras if p not in NO_ES_COMBUSTIBLE}
    if "TANQUE" not in palabras or not pedido:
        return []
    return [n for n in raiz.hijos if n.tipo == "tanque"
            and pedido <= set(re.findall(r"[A-Z0-9]+", _sin_tildes(n.datos["combustible"]).upper()))]


# ---------- vecindad ----------

def _plural(cantidad: int, uno: str, varios: str) -> str:
    return f"{cantidad} {uno if cantidad == 1 else varios}"


def _mangueras(nodo: Nodo) -> int:
    return sum(1 for n in nodo.recorrer() if n.tipo == "manguera")


def _nombre(nodo: Nodo) -> str:
    return f"{NOMBRES[nodo.tipo]} {nodo.codigo}"


def _estado(nodo: Nodo) -> str:
    return "en servicio" if nodo.datos.get("activo", True) else "fuera de servicio"


def _datos(nodo: Nodo) -> dict:
    d = nodo.datos
    if nodo.tipo == "estacion":
        todos = list(nodo.recorrer())
        return {"islas": sum(n.tipo == "isla" for n in todos), "surtidores": sum(n.tipo == "surtidor" for n in todos),
                "mangueras": sum(n.tipo == "manguera" for n in todos), "tanques": sum(n.tipo == "tanque" for n in todos)}
    if nodo.tipo == "isla":
        return {"surtidores": len(nodo.hijos), "mangueras": _mangueras(nodo), "estado": _estado(nodo)}
    if nodo.tipo == "surtidor":
        return {"mangueras": len(nodo.hijos), "estado": _estado(nodo)}
    if nodo.tipo == "manguera":
        return {"combustible": d["combustible"], "ramal": d["ramal"], "tanque": d["tanque"], "estado": _estado(nodo)}
    if nodo.tipo == "ramal":
        estado = "retirado" if not d["activo"] else "en uso" if d["manguera"] else "libre"
        return {"combustible": d["combustible"], "tanque": nodo.padre.codigo, "manguera": d["manguera"] or "ninguna",
                "estado": estado}
    datos = {"combustible": d["combustible"]}
    if s := d.get("stock"):
        datos |= {"stock": formato.cantidad(s["stockGal"], s.get("unidad")),
                  "capacidad": formato.cantidad(s["capacidadGal"], s.get("unidad")),
                  "porcentaje": formato.porcentaje(s["porcentaje"]), "nivel": s["nivel"].lower()}
    if d.get("minimo") is not None and d.get("critico") is not None:
        datos |= {"nivel mínimo": formato.cantidad(d["minimo"], d.get("unidad")),
                  "nivel crítico": formato.cantidad(d["critico"], d.get("unidad"))}
    activos = [r for r in nodo.hijos if r.datos["activo"]]
    return datos | {"ramales": len(activos), "ramales libres": sum(1 for r in activos if not r.datos["manguera"]),
                    "estado": _estado(nodo)}


def _contiene(nodo: Nodo) -> list[str]:
    if nodo.tipo == "estacion":
        return [f"Isla {h.codigo}: {_plural(len(h.hijos), 'surtidor', 'surtidores')}, "
                f"{_plural(_mangueras(h), 'manguera', 'mangueras')}" if h.tipo == "isla"
                else f"Tanque {h.codigo}: {h.datos['combustible']}, "
                     f"{_plural(sum(1 for r in h.hijos if r.datos['activo']), 'ramal', 'ramales')}"
                for h in nodo.hijos]
    if nodo.tipo == "isla":
        return [f"Surtidor {h.codigo}: {_plural(len(h.hijos), 'manguera', 'mangueras')}" for h in nodo.hijos]
    if nodo.tipo == "surtidor":
        return [f"Manguera {h.codigo}: {h.datos['combustible']}, ramal {h.datos['ramal']}, tanque {h.datos['tanque']}"
                + ("" if h.datos["activo"] else " (fuera de servicio)") for h in nodo.hijos]
    if nodo.tipo == "tanque":
        return [f"Ramal {h.codigo}: " + ("retirado" if not h.datos["activo"] else
                                         f"alimenta la manguera {h.datos['manguera']}" if h.datos["manguera"] else "libre")
                for h in nodo.hijos]
    return []


def _camino(nodo: Nodo) -> list[str]:
    """De la sede hacia la pieza; la manguera sigue hasta su combustible y el ramal hasta su manguera."""
    pasos, actual = [], nodo
    while actual is not None and actual.tipo != "estacion":
        pasos.insert(0, _nombre(actual))
        actual = actual.padre
    if nodo.tipo == "estacion":
        return [_nombre(nodo)]
    if nodo.tipo == "manguera":
        pasos += [f"Ramal {nodo.datos['ramal']}", f"Tanque {nodo.datos['tanque']}", nodo.datos["combustible"]]
    if nodo.tipo == "ramal" and nodo.datos["manguera"]:
        pasos.append(f"Manguera {nodo.datos['manguera']}")
    return pasos


def _reglas(nodo: Nodo) -> list[str]:
    reglas = list(REGLAS[nodo.tipo])
    if nodo.tipo == "surtidor" and nodo.datos.get("numero"):
        n = int(nodo.datos["numero"])
        reglas.insert(0, f"Sus mangueras toman los números {6 * (n - 1) + 1} a {6 * n} de la isla.")
    return reglas


def vecindad(nodo: Nodo) -> dict:
    """La pieza, su camino, lo que contiene directamente y las reglas de su tipo: lo que recibe el modelo."""
    return {"elemento": _nombre(nodo), "tipo": nodo.tipo, "datos": _datos(nodo), "camino": _camino(nodo),
            "contiene": _contiene(nodo), "reglas": _reglas(nodo)}

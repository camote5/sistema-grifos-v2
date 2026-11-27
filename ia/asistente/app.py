"""
Servicio del asistente de IA para la app del dueño (docs/v2/backend.md, 4.12) y para el panel del
administrador, que además consulta horarios, asistencia y anomalías del personal (4.14).

POST /api/v1/asistente/preguntar  {"pregunta": "..."}  con el token del dueño o del administrador.
Responde la redacción del modelo solo si cada cifra está respaldada por los datos de la API; si no,
o si el modelo no está disponible, responde la plantilla armada en código con los mismos datos.
"""
import logging
import re
from datetime import datetime

from fastapi import FastAPI, Header, HTTPException
from pydantic import BaseModel, Field

from . import config, modelo, proveedores
from .api_grifo import ClienteGrifo, ErrorApi
from .herramientas import (HERRAMIENTAS, HERRAMIENTAS_ADMIN, HERRAMIENTAS_COMPROBANTE, HERRAMIENTAS_ELEMENTO, LIMA,
                           herramientas_de, periodo)
from .verificacion import no_respaldados, piezas_no_respaldadas

ROLES = {"DUENO", "ADMIN"}
FUERA_DE_ALCANCE = ("Por ahora respondo sobre ventas, niveles de los tanques, merma de combustible "
                    "(tolerable, anomalía operativa o posible fuga), cuándo se acabará cada tanque y el equipamiento de "
                    "la playa. Pregúntame, por "
                    "ejemplo: ¿cuánto se vendió hoy?, ¿hay merma anormal esta semana? o ¿de qué tanque sale la "
                    "manguera M-1-1?")
FUERA_DE_ALCANCE_ADMIN = ("Respondo sobre ventas, tanques, merma, el equipamiento de la playa y el personal: horarios, asistencia, faltas, "
                          "tardanzas, horas extra y en falta, y anomalías. Pregúntame, por ejemplo: ¿cuántas horas "
                          "extra tiene Rosa en esta quincena?")

app = FastAPI(title="Asistente del grifo", docs_url=None, redoc_url=None, openapi_url=None)
registro = logging.getLogger("asistente")


class Pregunta(BaseModel):
    pregunta: str = Field(min_length=2, max_length=500)
    # Solo en el centro: el código de la sede sobre la que se pregunta.
    sede: str | None = Field(default=None, max_length=10)


ELIGE_UNA_SEDE = ("Respondo de una sede a la vez. Dime de cuál escribiendo su código en la pregunta, por ejemplo: "
                  "«¿cuánto se vendió hoy en la sede …?»")


def _sede(cuerpo: Pregunta) -> tuple[str | None, str | None]:
    """
    (código, URL de su API) en el centro; (None, None) en una sede, donde se pregunta a API_URL. La sede llega en
    «sede» o nombrada en la propia pregunta (una sola, como palabra completa). Si no se puede saber cuál es,
    devuelve ("", None) y el asistente pide elegirla.
    """
    if not config.SEDES:
        return None, None
    if cuerpo.sede is None or not cuerpo.sede.strip():
        # palabras completas, con sus tildes: «está» no es la sede EST
        palabras = set(re.findall(r"[^\W_]+", cuerpo.pregunta.upper()))
        nombradas = [codigo for codigo in config.SEDES if codigo in palabras]
        return (nombradas[0], config.SEDES[nombradas[0]]) if len(nombradas) == 1 else ("", None)
    codigo = cuerpo.sede.strip().upper()
    if codigo not in config.SEDES:
        # sin listar los códigos: esta respuesta sale antes de comprobar el token
        raise HTTPException(422, "Indica la sede sobre la que preguntas (su código en «sede»)")
    return codigo, config.SEDES[codigo]


def _elige_una_sede() -> dict:
    return {"herramienta": "fuera_de_alcance", "eleccion": "sede", "respuesta": ELIGE_UNA_SEDE, "origen": "plantilla",
            "verificada": True, "datos": None, "modelo": None,
            "generadoEn": datetime.now(LIMA).isoformat(timespec="seconds")}


@app.get("/api/v1/asistente/salud")
def salud() -> dict:
    modelos = proveedores.descripcion()
    return {"estado": "OK", "modelo": modelos["principal"], "respaldo": modelos["respaldo"]}


@app.post("/api/v1/asistente/preguntar")
def preguntar(cuerpo: Pregunta, authorization: str = Header(default="")) -> dict:
    if not authorization.startswith("Bearer "):
        raise HTTPException(401, "Inicia sesión para usar el asistente")
    sede, api_de_la_sede = _sede(cuerpo)
    # En el centro sin sede nombrada solo se responde «precios» (el panorama es de la empresa), y solo si se conoce el
    # centro (IA_CENTRO_URL): ahí se verifica el token y se lee el panorama. Lo demás pide elegir una sede.
    sin_sede = sede == ""
    if sin_sede and not config.CENTRO_URL:
        return _elige_una_sede()
    cliente = ClienteGrifo(authorization.removeprefix("Bearer "), config.CENTRO_URL if sin_sede else api_de_la_sede)
    try:
        yo = cliente.get("/api/v1/auth/yo")
        if (sede or sin_sede) and yo.get("rol") != "DUENO":
            raise HTTPException(403, "El asistente del centro es para el dueño")
        if yo.get("rol") not in ROLES:
            raise HTTPException(403, "El asistente es para el dueño y el administrador")
        rol = yo["rol"]
        disponibles = herramientas_de(rol)  # el dueño nunca recibe las consultas del personal
        eleccion = modelo.elegir(cuerpo.pregunta, rol)
        nombre = eleccion["herramienta"] if eleccion["herramienta"] in disponibles else "fuera_de_alcance"
        if sin_sede and nombre != "precios":
            return _elige_una_sede()
        # «modelo» es el que redactó la respuesta; None mientras salga una plantilla armada en código
        base = {"herramienta": nombre, "eleccion": eleccion["por"], "modelo": None,
                "generadoEn": datetime.now(LIMA).isoformat(timespec="seconds")} | ({"sede": sede} if sede else {})
        if nombre == "fuera_de_alcance":
            return base | {"respuesta": FUERA_DE_ALCANCE_ADMIN if rol == "ADMIN" else FUERA_DE_ALCANCE,
                           "origen": "plantilla", "verificada": True, "datos": None}
        nombre_periodo = eleccion["periodo"]
        if nombre_periodo == "quincena" and nombre in HERRAMIENTAS:
            nombre_periodo = "mes"  # los reportes de ventas son diarios, semanales o mensuales
        per = periodo(nombre_periodo, eleccion.get("fecha"))
        if nombre in HERRAMIENTAS_ADMIN:
            resultado = disponibles[nombre](cliente, per, eleccion.get("trabajador"))
        elif nombre in HERRAMIENTAS_COMPROBANTE:
            resultado = disponibles[nombre](cliente, per, eleccion.get("comprobante"))
        elif nombre in HERRAMIENTAS_ELEMENTO:
            resultado = disponibles[nombre](cliente, per, eleccion.get("elemento"))
        elif nombre == "precios":
            resultado = disponibles[nombre](cliente, per, con_vigentes=not sin_sede)  # sin sede no hay precios vigentes
        else:
            resultado = disponibles[nombre](cliente, per)
    except ErrorApi as error:
        raise HTTPException(error.estado, str(error)) from error
    finally:
        cliente.cerrar()

    if resultado.solo_plantilla:
        return base | {"respuesta": resultado.plantilla, "origen": "plantilla", "verificada": True,
                       "datos": resultado.hechos}
    try:
        redaccion = modelo.redactar(cuerpo.pregunta, resultado.hechos)
    except modelo.ModeloNoDisponible:
        registro.warning("modelo no disponible: respondo con plantilla")
        return base | {"respuesta": resultado.plantilla, "origen": "plantilla", "verificada": True,
                       "datos": resultado.hechos}
    texto = redaccion.texto
    # En equipamiento los datos son códigos y conteos pequeños: tiene su propia verificación, más estricta.
    inventadas = (piezas_no_respaldadas(texto, resultado.hechos) if nombre in HERRAMIENTAS_ELEMENTO
                  else no_respaldados(texto, resultado.hechos, cuerpo.pregunta))
    if inventadas or not texto:
        registro.warning("redacción descartada; cifras sin respaldo: %s", sorted(map(str, inventadas)))
        return base | {"respuesta": resultado.plantilla, "origen": "plantilla", "verificada": True,
                       "datos": resultado.hechos}
    return base | {"respuesta": texto, "origen": "modelo", "verificada": True, "datos": resultado.hechos,
                   "modelo": redaccion.modelo}

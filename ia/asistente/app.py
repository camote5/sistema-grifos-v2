"""
Servicio del asistente de IA para la app del dueño (docs/v2/backend.md, 4.12) y para el panel del
administrador, que además consulta horarios, asistencia y anomalías del personal (4.14).

POST /api/v1/asistente/preguntar  {"pregunta": "..."}  con el token del dueño o del administrador.
Responde la redacción del modelo solo si cada cifra está respaldada por los datos de la API; si no,
o si el modelo no está disponible, responde la plantilla armada en código con los mismos datos.
"""
import logging
from datetime import datetime

from fastapi import FastAPI, Header, HTTPException
from pydantic import BaseModel, Field

from . import config, modelo
from .api_grifo import ClienteGrifo, ErrorApi
from .herramientas import HERRAMIENTAS, HERRAMIENTAS_ADMIN, HERRAMIENTAS_COMPROBANTE, LIMA, herramientas_de, periodo
from .verificacion import no_respaldados

ROLES = {"DUENO", "ADMIN"}
FUERA_DE_ALCANCE = ("Por ahora respondo sobre ventas, niveles de los tanques y merma de combustible "
                    "(tolerable, anomalía operativa o posible fuga). Pregúntame, por ejemplo: "
                    "¿cuánto se vendió hoy? o ¿hay merma anormal esta semana?")
FUERA_DE_ALCANCE_ADMIN = ("Respondo sobre ventas, tanques, merma y el personal: horarios, asistencia, faltas, "
                          "tardanzas, horas extra y en falta, y anomalías. Pregúntame, por ejemplo: ¿cuántas horas "
                          "extra tiene Rosa en esta quincena?")

app = FastAPI(title="Asistente del grifo", docs_url=None, redoc_url=None, openapi_url=None)
registro = logging.getLogger("asistente")


class Pregunta(BaseModel):
    pregunta: str = Field(min_length=2, max_length=500)
    # Solo en el centro: el código de la sede sobre la que se pregunta.
    sede: str | None = Field(default=None, max_length=10)


def _sede(cuerpo: Pregunta) -> tuple[str | None, str | None]:
    """(código, URL de su API) en el centro; (None, None) en una sede, donde se pregunta a API_URL."""
    if not config.SEDES:
        return None, None
    codigo = (cuerpo.sede or "").strip().upper()
    if codigo not in config.SEDES:
        # sin listar los códigos: esta respuesta sale antes de comprobar el token
        raise HTTPException(422, "Indica la sede sobre la que preguntas (su código en «sede»)")
    return codigo, config.SEDES[codigo]


@app.get("/api/v1/asistente/salud")
def salud() -> dict:
    return {"estado": "OK", "modelo": config.MODELO}


@app.post("/api/v1/asistente/preguntar")
def preguntar(cuerpo: Pregunta, authorization: str = Header(default="")) -> dict:
    if not authorization.startswith("Bearer "):
        raise HTTPException(401, "Inicia sesión para usar el asistente")
    sede, api_de_la_sede = _sede(cuerpo)
    cliente = ClienteGrifo(authorization.removeprefix("Bearer "), api_de_la_sede)
    try:
        yo = cliente.get("/api/v1/auth/yo")
        if sede and yo.get("rol") != "DUENO":
            raise HTTPException(403, "El asistente del centro es para el dueño")
        if yo.get("rol") not in ROLES:
            raise HTTPException(403, "El asistente es para el dueño y el administrador")
        rol = yo["rol"]
        disponibles = herramientas_de(rol)  # el dueño nunca recibe las consultas del personal
        eleccion = modelo.elegir(cuerpo.pregunta, rol)
        nombre = eleccion["herramienta"] if eleccion["herramienta"] in disponibles else "fuera_de_alcance"
        base = {"herramienta": nombre, "eleccion": eleccion["por"],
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
    inventadas = no_respaldados(redaccion, resultado.hechos, cuerpo.pregunta)
    if inventadas or not redaccion:
        registro.warning("redacción descartada; cifras sin respaldo: %s", sorted(map(str, inventadas)))
        return base | {"respuesta": resultado.plantilla, "origen": "plantilla", "verificada": True,
                       "datos": resultado.hechos}
    return base | {"respuesta": redaccion, "origen": "modelo", "verificada": True, "datos": resultado.hechos}

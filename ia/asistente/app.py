"""
Servicio del asistente de IA para la app del dueño (docs/v2/backend.md, 4.12).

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
from .herramientas import HERRAMIENTAS, LIMA, periodo
from .verificacion import no_respaldados

ROLES = {"DUENO", "ADMIN"}
FUERA_DE_ALCANCE = ("Por ahora respondo sobre ventas, niveles de los tanques y merma de combustible "
                    "(tolerable, anomalía operativa o posible fuga). Pregúntame, por ejemplo: "
                    "¿cuánto se vendió hoy? o ¿hay merma anormal esta semana?")

app = FastAPI(title="Asistente del grifo", docs_url=None, redoc_url=None, openapi_url=None)
registro = logging.getLogger("asistente")


class Pregunta(BaseModel):
    pregunta: str = Field(min_length=2, max_length=500)


@app.get("/api/v1/asistente/salud")
def salud() -> dict:
    return {"estado": "OK", "modelo": config.MODELO}


@app.post("/api/v1/asistente/preguntar")
def preguntar(cuerpo: Pregunta, authorization: str = Header(default="")) -> dict:
    if not authorization.startswith("Bearer "):
        raise HTTPException(401, "Inicia sesión para usar el asistente")
    cliente = ClienteGrifo(authorization.removeprefix("Bearer "))
    try:
        yo = cliente.get("/api/v1/auth/yo")
        if yo.get("rol") not in ROLES:
            raise HTTPException(403, "El asistente es para el dueño y el administrador")
        eleccion = modelo.elegir(cuerpo.pregunta)
        base = {"herramienta": eleccion["herramienta"], "eleccion": eleccion["por"],
                "generadoEn": datetime.now(LIMA).isoformat(timespec="seconds")}
        if eleccion["herramienta"] not in HERRAMIENTAS:
            return base | {"respuesta": FUERA_DE_ALCANCE, "origen": "plantilla", "verificada": True, "datos": None}
        per = periodo(eleccion["periodo"], eleccion.get("fecha"))
        resultado = HERRAMIENTAS[eleccion["herramienta"]](cliente, per)
    except ErrorApi as error:
        raise HTTPException(error.estado, str(error)) from error
    finally:
        cliente.cerrar()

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

"""
Servicio del asistente de IA para la app del dueño (docs/v2/backend.md, 4.12) y para el panel del
administrador, que además consulta horarios, asistencia y anomalías del personal (4.14).

POST /api/v1/asistente/preguntar  {"pregunta": "..."}  con el token del dueño o del administrador.
Responde la redacción del modelo solo si cada cifra está respaldada por los datos de la API; si no,
o si el modelo no está disponible, responde la plantilla armada en código con los mismos datos.
"""
import json
import logging
import queue
import re
import threading
import unicodedata
from datetime import date, datetime, timedelta

from fastapi import FastAPI, Header, HTTPException, Query
from fastapi.responses import StreamingResponse
from pydantic import BaseModel, Field
from pydantic_core import to_json

from . import (avisos, config, conversacion, modelo, novedades, pendientes, proveedores, retrospectiva, sedes, seguimiento,
               tutorial)
from . import historial as guardado
from .api_grifo import ClienteGrifo, ErrorApi
from .herramientas import (HERRAMIENTAS, HERRAMIENTAS_ADMIN, HERRAMIENTAS_COMPROBANTE, HERRAMIENTAS_ELEMENTO, LIMA,
                           PERIODOS, bloques_de, comparar_sedes, herramientas_de, periodo, que_hago,
                           quiebre_de_la_empresa)
from .verificacion import no_respaldados, piezas_no_respaldadas

ROLES = {"DUENO", "ADMIN"}
app = FastAPI(title="Asistente del grifo", docs_url=None, redoc_url=None, openapi_url=None)
registro = logging.getLogger("asistente")


class Turno(BaseModel):
    """
    Un turno anterior de la conversación, tal como el cliente lo guardó: la pregunta y el «contexto» de su respuesta.
    Los textos no se rechazan por largos: se recortan al limpiarlos (un turno que diera 422 trabaría la conversación).
    """
    pregunta: str = Field(min_length=1, max_length=4000)
    herramienta: str | None = Field(default=None, max_length=4000)
    periodo: str | None = Field(default=None, max_length=4000)
    fecha: str | None = Field(default=None, max_length=4000)
    trabajador: str | None = Field(default=None, max_length=4000)
    elemento: str | None = Field(default=None, max_length=4000)
    comprobante: str | None = Field(default=None, max_length=4000)
    sede: str | None = Field(default=None, max_length=4000)


TURNOS_DE_MEMORIA = 4
FECHA = re.compile(r"\d{4}-\d{2}-\d{2}")


def _corto(texto, largo: int = 80) -> str | None:
    """En una línea y recortado; None si no queda nada o no era texto."""
    return (" ".join(texto.split())[:largo].strip() or None) if isinstance(texto, str) else None


def _historial(turnos: list[Turno] | None, rol: str) -> list[dict]:
    """
    Los últimos turnos, limpios. Vienen del cliente, así que no se confía en ellos: solo cuentan los de una consulta
    con datos que el rol tiene (la charla no ocupa sitio), y lo que no esté en las listas se descarta o se recorta.
    Solo se usan para elegir la consulta.
    """
    consultas = herramientas_de(rol)
    limpios = []
    for turno in turnos or []:
        pregunta = _corto(turno.pregunta, 500)
        if turno.herramienta not in consultas or not pregunta:
            continue
        sede = (turno.sede or "").strip().upper()
        limpios.append({
            "pregunta": pregunta, "herramienta": turno.herramienta,
            "periodo": turno.periodo if turno.periodo in PERIODOS else None,
            "fecha": turno.fecha if turno.fecha and FECHA.fullmatch(turno.fecha) else None,
            "trabajador": _corto(turno.trabajador) if rol == "ADMIN" else None,
            "elemento": _corto(turno.elemento), "comprobante": _corto(turno.comprobante, 20),
            "sede": sede if sede in config.SEDES else None})
    return limpios[-TURNOS_DE_MEMORIA:]


def _contexto(herramienta: str, eleccion: dict, rol: str, sede: str | None) -> dict:
    """
    Lo que el cliente guarda de este turno para reenviarlo en «historial»: lo elegido, sin cifras. Los textos que
    escribió el modelo se acotan aquí, para que el contexto que sale de este servicio siempre se pueda reenviar.
    """
    fecha = eleccion.get("fecha")
    return {"herramienta": herramienta,
            "periodo": eleccion.get("periodo") if eleccion.get("periodo") in PERIODOS else None,
            "fecha": fecha if isinstance(fecha, str) and FECHA.fullmatch(fecha) else None,
            "trabajador": _corto(eleccion.get("trabajador")) if rol == "ADMIN" else None,
            "elemento": _corto(eleccion.get("elemento")), "comprobante": _corto(eleccion.get("comprobante"), 20),
            "sede": sede or None}


class Pregunta(BaseModel):
    pregunta: str = Field(min_length=2, max_length=500)
    # Los turnos anteriores de esta conversación (los guarda y reenvía el cliente). Solo ayudan a elegir la consulta.
    historial: list[Turno] | None = Field(default=None, max_length=40)
    # Solo en el centro: el código de la sede sobre la que se pregunta.
    sede: str | None = Field(default=None, max_length=10)
    # La primera pregunta tras «Nueva conversación»: queda marcada en el historial como inicio de conversación.
    nueva: bool = False


# Lo que el centro responde sin que se nombre una sede: es de toda la empresa, o no lleva datos.
SIN_SEDE = ("precios", "conversacion", "quiebre_de_stock", "comparar_sedes", "que_hago")
ELIGE_UNA_SEDE = ("Respondo de una sede a la vez. Dime de cuál escribiendo su código en la pregunta, por ejemplo: "
                  "«¿cuánto se vendió hoy en la sede …?»")


def _sede(cuerpo: Pregunta, de: dict[str, str]) -> tuple[str | None, str | None]:
    """
    (código, URL de su API) en el centro; (None, None) en una sede, donde se pregunta a API_URL. La sede llega en
    «sede», nombrada en la propia pregunta (por su código o por su nombre, ver sedes.py) o, si la pregunta no nombra
    ninguna ni dice «toda la empresa», es la del turno anterior. Si no se puede saber cuál es (ninguna, o más de una),
    devuelve ("", None) y el asistente pide elegirla.
    """
    if not config.SEDES:
        return None, None
    if cuerpo.sede is not None and cuerpo.sede.strip():
        codigo = cuerpo.sede.strip().upper()
        if codigo not in config.SEDES:
            # sin listar los códigos: esta respuesta sale antes de comprobar el token
            raise HTTPException(422, "Indica la sede sobre la que preguntas (su código en «sede»)")
        return codigo, config.SEDES[codigo]
    # En una pregunta corta de seguimiento vale la palabra suelta: «¿y la norte?».
    seguimiento = bool(cuerpo.historial) and len(cuerpo.pregunta.split()) <= PALABRAS_DE_UN_SEGUIMIENTO
    nombradas = sedes.nombradas(cuerpo.pregunta, de, suelto=seguimiento)
    if len(nombradas) == 1:
        return nombradas[0], config.SEDES[nombradas[0]]
    # Si la pregunta habla de sedes y no se sabe de cuál («la otra», «en total», una que no existe), no se hereda la
    # del turno anterior: es mejor pedir que elija que responder de la que no era.
    if (nombradas or not cuerpo.historial or sedes.de_toda_la_empresa(cuerpo.pregunta)
            or sedes.habla_de_sedes(cuerpo.pregunta, de)):
        return "", None
    anterior = (cuerpo.historial[-1].sede or "").strip().upper()
    return (anterior, config.SEDES[anterior]) if anterior in config.SEDES else ("", None)


PALABRAS_DE_UN_SEGUIMIENTO = 6
PALABRAS_DE_UNA_SEDE = 4


def _elige_una_sede(de: dict[str, str] | None = None, contexto: dict | None = None) -> dict:
    """
    Con «de» (ya se comprobó quién pregunta) dice los nombres de las sedes; sin él, el aviso de siempre. Con «contexto»
    el cliente guarda la pregunta pendiente: si la persona contesta solo con la sede, se le responde esa pregunta.
    """
    texto = (f"Respondo de una sede a la vez. Dime de cuál: {sedes.lista(de)}." if de and len(de) > 1
             else ELIGE_UNA_SEDE)
    return {"herramienta": "fuera_de_alcance", "eleccion": "sede", "respuesta": texto, "origen": "plantilla",
            "verificada": True, "datos": None, "modelo": None,
            "generadoEn": datetime.now(LIMA).isoformat(timespec="seconds")} | ({"contexto": contexto} if contexto else {})


@app.get("/api/v1/asistente/salud")
def salud() -> dict:
    modelos = proveedores.descripcion()
    return {"estado": "OK", "modelo": modelos["principal"], "respaldo": modelos["respaldo"]}


# «mañana» como día («¿quién trabaja mañana?», «horario de mañana»), no como parte del día ni como turno («en la
# mañana», «esta mañana», «turno de mañana», «¿quién está de mañana?»). «Pasado mañana» son dos días.
MANANA = re.compile(r"(pasado\s+)?\bma[ñn]ana\b")
NO_ES_EL_DIA = re.compile(r"(?:\b(?:la|esta|media|cada|buena|hasta|turnos?|turno\s+de|(?:los|las)\s+de|est[aá]n?\s+de"
                          r"|tocan?\s+de|trabajan?\s+de|entran?\s+de)|turnos?\s*:)\s*$")
# Consultas de lo que ya pasó: de un día que todavía no llega no hay nada que responder.
DE_LO_PASADO = ("ventas", "merma", "asistencia", "anomalias", "ventas_operador", "sesiones_operador", "cajas")
DE_HORARIO = re.compile(r"\b(?:qui[eé]n(?:es)?|trabaj\w*|abr\w+|cierr\w+|turnos?|horarios?|descans\w+)\b")


def _plano(pregunta: str) -> str:
    """En minúsculas, con la ñ en una sola letra y los espacios de sobra fuera."""
    return " ".join(unicodedata.normalize("NFC", pregunta).lower().split())


def _dice_manana(pregunta: str) -> int:
    """Cuántos días adelante pide la pregunta al decir «mañana» como día (1, o 2 con «pasado mañana»); 0 si no lo dice."""
    texto = _plano(pregunta)
    for dicho in MANANA.finditer(texto):
        if not NO_ES_EL_DIA.search(texto[:dicho.start()]):
            return 2 if dicho.group(1) else 1
    return 0


def _con_manana(eleccion: dict, pregunta: str, hoy) -> dict:
    """
    Si la pregunta dice «mañana» como día, el periodo es esa fecha: la calcula el código, no el modelo. No pisa una
    semana, un mes, una quincena ni una fecha concreta que ya se eligió, ni una pregunta que también dice hoy o ayer.
    """
    dias = _dice_manana(pregunta)
    if (not dias or re.search(r"\b(?:hoy|ayer)\b", _plano(pregunta)) or eleccion.get("periodo") in ("semana", "mes", "quincena")
            or (eleccion.get("periodo") == "fecha" and eleccion.get("fecha"))):
        return eleccion
    return eleccion | {"periodo": "fecha", "fecha": (hoy + timedelta(days=dias)).isoformat()}


def _al_horario(eleccion: dict, pregunta: str, disponibles: dict, hoy) -> dict:
    """
    «¿Quién trabaja mañana?» es una pregunta de horario aunque se haya elegido la asistencia (que mira lo ya trabajado)
    o no se haya reconocido: de un día que viene, quién trabaja lo dice la programación.
    """
    if (eleccion.get("periodo") != "fecha" or "horario" not in disponibles
            or eleccion.get("herramienta") not in ("asistencia", "fuera_de_alcance")):
        return eleccion
    try:
        futuro = date.fromisoformat(eleccion.get("fecha") or "") > hoy
    except ValueError:
        return eleccion
    if futuro and (eleccion["herramienta"] == "asistencia" or DE_HORARIO.search(_plano(pregunta))):
        return eleccion | {"herramienta": "horario"}
    return eleccion


def _conversar(pregunta: str, persona: str | None, rol: str) -> dict:
    """
    Un saludo o una charla: no se consultó ningún dato. El modelo solo redacta un saludo, un «gracias» o una despedida,
    y su texto se entrega solo si no trae ninguna cifra, no nombra nada del grifo y no promete nada; lo que el
    asistente puede contar lo agrega el código. Lo demás («¿qué puedes hacer?», «ok», una charla que no es ninguna de
    esas), sin modelo o con una redacción que no pasa: la plantilla.
    """
    ahora = datetime.now(LIMA)
    tipo = conversacion.tipo_de(pregunta)
    en_plantilla = {"respuesta": conversacion.plantilla(tipo, persona, rol, ahora), "origen": "plantilla",
                    "verificada": True, "datos": None}
    if tipo not in conversacion.REDACTA:
        return en_plantilla
    try:
        redaccion = modelo.conversar(pregunta, persona, rol, ahora)
    except modelo.ModeloNoDisponible:
        retrospectiva.anotar("modelo_no_disponible", paso="conversar")
        return en_plantilla
    texto = redaccion.texto.strip()
    if not conversacion.aceptable(texto):
        retrospectiva.anotar("conversacion_no_aceptable", modelo=redaccion.modelo, texto=texto)
        registro.warning("conversación descartada: traía una cifra o algo del grifo sin datos")
        return en_plantilla
    return {"respuesta": conversacion.con_temas(texto, rol) if tipo == "saludo" else texto, "origen": "modelo",
            "verificada": True, "datos": None, "modelo": redaccion.modelo}


def _presentar(respuesta: dict) -> dict:
    """Lo que toda respuesta lleva al salir: de qué sede es (en el centro), su estructura y el gesto de PetroIA."""
    # En el centro, una respuesta con datos dice siempre de qué sede es.
    if respuesta.get("sedeNombre") and respuesta.get("datos") is not None:
        sede, nombre = respuesta["sede"], respuesta["sedeNombre"]
        etiqueta = nombre if nombre == sede else f"{nombre} ({sede})"
        respuesta["respuesta"] = f"{etiqueta}. {respuesta['respuesta']}"
        if respuesta.get("bloques"):
            primero = respuesta["bloques"][0]
            respuesta["bloques"] = [primero | {"titulo": f"{etiqueta} · {primero['titulo']}"}] + respuesta["bloques"][1:]
    # Toda respuesta lleva estructura: un saludo, un aviso o «fuera de alcance» también (sin datos, sin resumen).
    if not respuesta.get("bloques"):
        respuesta["bloques"] = conversacion.bloques(respuesta["respuesta"])
    respuesta.setdefault("resumen", None)
    respuesta.setdefault("gesto", "tranquilo")   # el de PetroIA al responder (4.28); avisos y novedades traen el suyo
    return respuesta


def _compuesta(cuerpo: Pregunta, authorization: str, identidad: dict) -> dict | None:
    """
    Una pregunta que pide dos o tres consultas distintas (4.32): cada parte se responde como una pregunta propia —con
    su elección, sus datos y su verificación— y las respuestas se entregan juntas, en orden. None si la pregunta no es
    compuesta o si alguna parte no dio datos: entonces se responde entera, como siempre.
    """
    partes = seguimiento.partes(cuerpo.pregunta)
    if not partes or not authorization.startswith("Bearer "):
        return None
    sede = cuerpo.sede
    if config.SEDES and not (sede and sede.strip()):
        token = authorization.removeprefix("Bearer ")
        de = sedes.nombres((lambda: ClienteGrifo(token, config.CENTRO_URL)) if config.CENTRO_URL else None)
        sede = _sede(cuerpo, de)[0] or None   # la sede se dice una vez y vale para todas las partes
    respuestas = []
    for parte in partes:
        respuesta = _responder(Pregunta(pregunta=parte, sede=sede), authorization, identidad)
        if respuesta.get("datos") is None:
            return None
        respuestas.append(respuesta)
    primera, ultima = respuestas[0], respuestas[-1]
    resumenes = [r["resumen"] for r in respuestas if r.get("resumen")]
    return {"herramienta": "compuesta", "eleccion": "partes", "contexto": ultima["contexto"],
            "modelo": next((r["modelo"] for r in respuestas if r.get("modelo")), None),
            "generadoEn": ultima["generadoEn"], "respuesta": " ".join(r["respuesta"] for r in respuestas),
            "bloques": [bloque for r in respuestas for bloque in r["bloques"]],
            "resumen": " ".join(resumenes) or None,
            "origen": "modelo" if any(r["origen"] == "modelo" for r in respuestas) else "plantilla", "verificada": True,
            "datos": {r["herramienta"]: r["datos"] for r in respuestas}} \
        | {campo: primera[campo] for campo in ("sede", "sedeNombre") if campo in primera}


def _con_sugerencias(respuesta: dict, cuerpo: Pregunta, identidad: dict) -> dict:
    """
    Con qué seguir (4.32): tras una respuesta con datos, consultas vecinas; si la pregunta no se entendió, las que
    parecen venir al caso. Las escribe el código. No pisa las que ya trae la respuesta (las guías del tutorial).
    """
    rol = identidad.get("rol")
    sin_entender = respuesta.pop("sinEntender", False)
    if "sugerencias" in respuesta or rol not in ROLES:
        return respuesta
    contexto = respuesta.get("contexto") or {}
    if respuesta.get("datos") is not None and respuesta["herramienta"] != "compuesta":
        sugerencias = seguimiento.despues_de(respuesta["herramienta"], contexto.get("periodo"), rol)
    elif respuesta["herramienta"] == "fuera_de_alcance" and sin_entender:
        reconocido, sugerencias = seguimiento.aclarar(cuerpo.pregunta, rol)
        if reconocido:
            respuesta["respuesta"] = seguimiento.no_entendi(identidad.get("nombre"))
    else:
        sugerencias = []
    return respuesta | {"sugerencias": sugerencias} if sugerencias else respuesta


@app.post("/api/v1/asistente/preguntar")
def preguntar(cuerpo: Pregunta, authorization: str = Header(default="")) -> dict:
    return _preguntar(cuerpo, authorization)


@app.post("/api/v1/asistente/preguntar/progresivo")
def preguntar_progresivo(cuerpo: Pregunta, authorization: str = Header(default="")) -> StreamingResponse:
    """
    La misma pregunta, respondida en dos tiempos (4.32): una línea JSON con los datos ya consultados, en cuanto están
    (`etapa: "datos"`, con la plantilla), y otra con la respuesta completa (`etapa: "final"`), que es la misma de
    `/preguntar`. Si no hay nada que redactar llega solo la final. Un error antes de la primera línea responde con su
    estado, como siempre; después, llega como `etapa: "error"`.
    """
    cola: queue.Queue = queue.Queue()

    def trabajar():
        try:
            final = _preguntar(cuerpo, authorization, lambda parcial: cola.put(("datos", parcial)))
            cola.put(("final", final))
        except BaseException as error:  # noqa: BLE001 — viaja a quien espera la cola
            cola.put(("error", error))

    threading.Thread(target=trabajar, daemon=True).start()
    etapa, cosa = cola.get()
    if etapa == "error":
        raise cosa

    def lineas(etapa=etapa, cosa=cosa):
        while True:
            # con to_json las cifras salen igual que en /preguntar (un Decimal, como texto)
            yield to_json(cosa | {"etapa": etapa}) + b"\n"
            if etapa == "final":
                return
            etapa, cosa = cola.get()
            if etapa == "error":
                detalle = cosa.detail if isinstance(cosa, HTTPException) else "El asistente no pudo terminar la respuesta"
                yield json.dumps({"etapa": "error", "detail": detalle}, ensure_ascii=False) + "\n"
                return

    # Sin búfer en nginx: la primera línea tiene que salir antes de que el modelo termine de redactar.
    return StreamingResponse(lineas(), media_type="application/x-ndjson",
                             headers={"X-Accel-Buffering": "no", "Cache-Control": "no-store"})


def _preguntar(cuerpo: Pregunta, authorization: str, al_tener_datos=None) -> dict:
    identidad: dict = {}
    retrospectiva.empezar()
    try:
        respuesta = _compuesta(cuerpo, authorization, identidad)
        if respuesta is None:
            parcial = None if al_tener_datos is None else \
                (lambda datos: al_tener_datos(_presentar(dict(datos)) | {"parcial": True}))
            respuesta = _responder(cuerpo, authorization, identidad, parcial)
        respuesta = _con_sugerencias(respuesta, cuerpo, identidad)
    except Exception:
        retrospectiva.cerrar(None, None, None)   # una pregunta que falla no deja tropiezos
        raise
    # Los tropiezos de esta respuesta quedan en la retrospectiva (4.30). Si no se puede guardar, la respuesta sale igual.
    try:
        retrospectiva.cerrar(cuerpo.pregunta, identidad.get("rol"), respuesta, bool(cuerpo.historial))
    except Exception:  # noqa: BLE001 — la retrospectiva nunca tumba una respuesta ya armada
        registro.warning("no se pudo guardar la retrospectiva", exc_info=True)
    _presentar(respuesta)
    # Lo respondido queda en el historial de quien preguntó. Si no se puede guardar, la respuesta sale igual.
    try:
        de = None if not config.HISTORIAL else _identidad(authorization) if config.SEDES else identidad.get("quien")
        respuesta["turnoId"] = guardado.guardar(de, cuerpo.pregunta, respuesta, cuerpo.nueva)
    except Exception:  # noqa: BLE001 — el historial nunca tumba una respuesta ya armada
        registro.warning("no se pudo guardar el historial", exc_info=True)
        respuesta["turnoId"] = None
    return respuesta


def _identidad(authorization: str) -> str | None:
    """
    De quién es el historial, según su propio token: en una sede lo dice su API; en el centro, ms-central (allí solo
    entra el dueño). Nunca sale de un parámetro. None: no hay a quién atribuirlo.
    """
    if not authorization.startswith("Bearer "):
        raise HTTPException(401, "Inicia sesión para usar el asistente")
    if config.SEDES and not config.CENTRO_URL:
        return None
    cliente = ClienteGrifo(authorization.removeprefix("Bearer "), config.CENTRO_URL if config.SEDES else None)
    try:
        yo = cliente.get("/api/v1/auth/yo")
    except ErrorApi as error:
        raise HTTPException(error.estado, str(error)) from error
    finally:
        cliente.cerrar()
    if not isinstance(yo, dict) or yo.get("rol") not in ROLES or (config.SEDES and yo.get("rol") != "DUENO"):
        raise HTTPException(403, "El asistente es para el dueño y el administrador")
    return guardado.quien(yo)


@app.get("/api/v1/asistente/historial")
def leer_historial(antes: int | None = Query(default=None, ge=1), limite: int = Query(default=guardado.POR_PAGINA, ge=1, le=100),
                   authorization: str = Header(default="")) -> dict:
    """Los turnos guardados de quien pregunta, del más viejo al más nuevo; «antes» pide la página anterior."""
    return guardado.leer(_identidad(authorization), antes, limite)


def _quien_mira(authorization: str) -> tuple[str | None, ClienteGrifo]:
    """De quién es el chat y un cliente con su token (contra el centro o contra la sede)."""
    de = _identidad(authorization)
    return de, ClienteGrifo(authorization.removeprefix("Bearer "), config.CENTRO_URL if config.SEDES else None)


def _redactor_de_avisos():
    """
    Redacta un aviso con el modelo y lo acepta solo si cada cifra está en sus hechos, nombra a quien corresponde y no
    acusa ni decide; si no, None (sale la plantilla).
    """
    def redactar(aviso: avisos.Aviso):
        try:
            redaccion = modelo.avisar(aviso.hechos)
        except modelo.ModeloNoDisponible:
            registro.warning("modelo no disponible: el aviso sale con plantilla")
            retrospectiva.anotar("modelo_no_disponible", paso="avisar")
            return None
        inventadas = no_respaldados(redaccion.texto, aviso.hechos)
        reparos = avisos.reparos(redaccion.texto, aviso)
        if inventadas or reparos or not redaccion.texto:
            registro.warning("aviso descartado; cifras sin respaldo: %s; reparos: %s",
                             sorted(map(str, inventadas)), reparos)
            retrospectiva.anotar("aviso_descartado", modelo=redaccion.modelo, cifras=retrospectiva.legibles(inventadas),
                                 reparos=reparos, texto=redaccion.texto)
            return None
        return redaccion.texto, redaccion.modelo
    return redactar


@app.post("/api/v1/asistente/avisos/revisar")
def revisar_avisos(authorization: str = Header(default="")) -> dict:
    """
    Lo que el panel o la app piden al abrir y cada cierto tiempo: el asistente revisa los hallazgos con el token de
    quien mira y deja en su chat lo que merece aviso. Devuelve los avisos nuevos y cuántos tiene sin leer.
    """
    de, cliente = _quien_mira(authorization)
    retrospectiva.empezar()
    try:
        nuevos = avisos.revisar(de, cliente, _redactor_de_avisos())
    except ErrorApi as error:
        # Es una consulta de fondo que la persona no pidió: un fallo de otro servicio (aunque sea un 401 suyo) no debe
        # llegarle como error ni cerrarle la sesión. La sesión ya se comprobó arriba.
        registro.warning("avisos: no se pudo revisar: %s (%s)", error, error.estado)
        nuevos = []
    finally:
        cliente.cerrar()
        try:   # los avisos que el modelo redactó mal quedan en la retrospectiva (4.30), sin pregunta
            retrospectiva.cerrar(None, de.split(":")[0] if de else None, None)
        except Exception:  # noqa: BLE001 — la retrospectiva nunca tumba la revisión
            registro.warning("no se pudo guardar la retrospectiva", exc_info=True)
    return {"nuevos": nuevos, "sinLeer": avisos.sin_leer(de)}


@app.post("/api/v1/asistente/novedades/revisar")
def revisar_novedades(authorization: str = Header(default="")) -> dict:
    """
    Lo que el panel y la app piden cada 20 s y al llegar el evento «novedad»: el asistente escribe en el chat de quien
    mira las novedades que aún no vio, con plantillas y sin el modelo (4.28). Si no se puede saber quién mira, responde
    como la revisión de avisos (401, 403 o el error de la API): un «sinLeer: 0» falso borraría el contador. Ya sabido
    quién es, si la API o el centro no dan las novedades responde 200 sin mensajes nuevos, su «sinLeer» y sin avanzar.
    """
    de, cliente = _quien_mira(authorization)
    try:
        rol, _, usuario = (de or "").partition(":")
        return novedades.revisar(de, rol, usuario, cliente)
    finally:
        cliente.cerrar()


@app.get("/api/v1/asistente/pendientes")
def leer_pendientes(authorization: str = Header(default="")) -> dict:
    """
    Lo que sigue sin resolver, por prioridad (4.28, «Pendientes»): la lista fija sobre el chat. Se calcula cada vez con
    el token de quien mira y no guarda nada. Mismos roles que el resto del asistente; un centro que no puede comprobar
    quién mira (sin IA_CENTRO_URL) no entrega nada.
    """
    de, cliente = _quien_mira(authorization)
    try:
        if not config.SEDES:
            return pendientes.calcular(cliente)
        if not config.CENTRO_URL:
            raise HTTPException(403, "El asistente es para el dueño y el administrador")
        token = authorization.removeprefix("Bearer ")
        return pendientes.calcular(cliente, sedes.nombres(lambda: ClienteGrifo(token, config.CENTRO_URL)))
    finally:
        cliente.cerrar()


def _solo_el_dueno(authorization: str) -> None:
    """La retrospectiva mezcla preguntas de todos los que usan esta máquina: solo la lee el dueño, con su propio token."""
    if not authorization.startswith("Bearer "):
        raise HTTPException(401, "Inicia sesión para usar el asistente")
    if config.SEDES and not config.CENTRO_URL:
        raise HTTPException(403, "La retrospectiva es para el dueño")
    cliente = ClienteGrifo(authorization.removeprefix("Bearer "), config.CENTRO_URL if config.SEDES else None)
    try:
        yo = cliente.get("/api/v1/auth/yo")
    except ErrorApi as error:
        raise HTTPException(error.estado, str(error)) from error
    finally:
        cliente.cerrar()
    if not isinstance(yo, dict) or yo.get("rol") != "DUENO":
        raise HTTPException(403, "La retrospectiva es para el dueño")


@app.get("/api/v1/asistente/retrospectiva")
def leer_retrospectiva(dias: int = Query(default=30, ge=1, le=365), authorization: str = Header(default="")) -> dict:
    """El árbol de tropiezos del asistente de esta máquina en los últimos «dias» días (4.30). Solo para el dueño."""
    _solo_el_dueno(authorization)
    return retrospectiva.resumen(dias)


@app.get("/api/v1/asistente/retrospectiva/candidatos")
def leer_candidatos(authorization: str = Header(default="")) -> dict:
    """Los tropiezos como casos propuestos para el banco de preguntas (4.30). Solo para el dueño."""
    _solo_el_dueno(authorization)
    return {"candidatos": retrospectiva.candidatos()}


@app.get("/api/v1/asistente/avisos")
def contar_avisos(authorization: str = Header(default="")) -> dict:
    return {"sinLeer": avisos.sin_leer(_identidad(authorization))}


@app.post("/api/v1/asistente/avisos/leidos")
def marcar_avisos_leidos(authorization: str = Header(default="")) -> dict:
    avisos.marcar_leidos(_identidad(authorization))
    return {"sinLeer": 0}


@app.delete("/api/v1/asistente/historial")
def borrar_historial(authorization: str = Header(default="")) -> dict:
    return {"borrados": guardado.borrar(_identidad(authorization))}


def _responder(cuerpo: Pregunta, authorization: str, identidad: dict | None = None, al_tener_datos=None) -> dict:
    if not authorization.startswith("Bearer "):
        raise HTTPException(401, "Inicia sesión para usar el asistente")
    token = authorization.removeprefix("Bearer ")
    # Solo en el centro: cómo se llama cada sede, para reconocerla en la pregunta y para decirla en la respuesta.
    de = sedes.nombres((lambda: ClienteGrifo(token, config.CENTRO_URL)) if config.CENTRO_URL else None) \
        if config.SEDES else {}
    sede, api_de_la_sede = _sede(cuerpo, de)
    # En el centro sin sede nombrada solo se responden «precios» (el panorama es de la empresa) y el quiebre de stock
    # (de todas las sedes), y solo si se conoce el centro (IA_CENTRO_URL): ahí se verifica el token. Lo demás pide
    # elegir una sede.
    sin_sede = sede == ""
    if sin_sede and not config.CENTRO_URL:
        return _elige_una_sede()
    cliente = ClienteGrifo(token, config.CENTRO_URL if sin_sede else api_de_la_sede)
    try:
        yo = cliente.get("/api/v1/auth/yo")
        if identidad is not None and isinstance(yo, dict):
            identidad["quien"] = guardado.quien(yo)
            identidad["rol"] = yo.get("rol")
            identidad["nombre"] = conversacion.primer_nombre(yo)
        if (sede or sin_sede) and yo.get("rol") != "DUENO":
            raise HTTPException(403, "El asistente del centro es para el dueño")
        if yo.get("rol") not in ROLES:
            raise HTTPException(403, "El asistente es para el dueño y el administrador")
        rol = yo["rol"]
        persona = conversacion.primer_nombre(yo)
        disponibles = herramientas_de(rol)  # el dueño nunca recibe las consultas del personal
        historial = _historial(cuerpo.historial, rol)
        # «¿Cómo cierro una caja?»: una guía del panel escrita en código (4.31). No se le pregunta al modelo.
        # Las guías se reparten por el rol del token: el administrador no recibe las que son del dueño.
        if rol == "ADMIN" and (guia := tutorial.responder(cuerpo.pregunta, rol)):
            return {"herramienta": "tutorial", "eleccion": "palabras", "modelo": None,
                    "contexto": _contexto("tutorial", {}, rol, sede),
                    "generadoEn": datetime.now(LIMA).isoformat(timespec="seconds")} | guia
        # La persona contestó al aviso «dime de cuál» solo con la sede: se responde la pregunta que quedó pendiente.
        # (Precios y quiebre de stock se responden sin sede: tras ellos no quedó nada pendiente y se elige de nuevo.)
        if (sede and historial and historial[-1]["sede"] is None and historial[-1]["herramienta"] not in SIN_SEDE
                and len(cuerpo.pregunta.split()) <= PALABRAS_DE_UNA_SEDE):
            eleccion = {campo: historial[-1].get(campo) for campo in
                        ("herramienta", "periodo", "fecha", "trabajador", "elemento", "comprobante")} | {"por": "sede"}
            eleccion["periodo"] = eleccion["periodo"] or "hoy"
        else:
            hoy = datetime.now(LIMA).date()
            elegida = modelo.elegir(cuerpo.pregunta, rol, historial)
            eleccion = _al_horario(_con_manana(elegida, cuerpo.pregunta, hoy), cuerpo.pregunta, disponibles, hoy)
            if eleccion != elegida:
                retrospectiva.anotar("periodo_corregido", **{
                    cual: {campo: e.get(campo) for campo in ("herramienta", "periodo", "fecha")}
                    for cual, e in (("antes", elegida), ("despues", eleccion))})
        nombre = (eleccion["herramienta"] if eleccion["herramienta"] in disponibles
                  or eleccion["herramienta"] == "conversacion" else "fuera_de_alcance")
        if nombre != eleccion["herramienta"]:
            retrospectiva.anotar("consulta_no_permitida", elegida=eleccion["herramienta"])
        if sin_sede and nombre not in SIN_SEDE:
            return _elige_una_sede(de, _contexto(nombre, eleccion, rol, None) if nombre in disponibles else None)
        if nombre == "comparar_sedes":
            # Compara las sedes que nombra la pregunta, o todas: la sede de la petición o del turno anterior no la
            # recorta, y solo si nombra una sola la respuesta se presenta como de esa sede.
            comparadas = sedes.nombradas(cuerpo.pregunta, de)
            sede = comparadas[0] if len(comparadas) == 1 else ""
        elif nombre == "que_hago" and config.SEDES:
            # Como GET /asistente/pendientes: en el centro, los de todas las sedes; la sede de la petición o del turno
            # anterior no la recorta ni le pone nombre a la respuesta.
            sede = ""
        # «modelo» es el que redactó la respuesta; None mientras salga una plantilla armada en código
        contexto = _contexto(nombre, eleccion, rol, sede)
        base = {"herramienta": nombre, "eleccion": eleccion["por"], "modelo": None, "contexto": contexto,
                "generadoEn": datetime.now(LIMA).isoformat(timespec="seconds")} \
            | ({"sede": sede, "sedeNombre": de.get(sede, sede)} if sede else {})
        if nombre == "fuera_de_alcance":
            retrospectiva.anotar("sin_respuesta")
            return base | {"respuesta": conversacion.fuera_de_alcance(persona, rol), "sinEntender": True,
                           "origen": "plantilla", "verificada": True, "datos": None}
        if nombre == "conversacion":
            return base | _conversar(cuerpo.pregunta, persona, rol)
        nombre_periodo = eleccion["periodo"]
        if nombre_periodo == "quincena" and nombre in HERRAMIENTAS:
            nombre_periodo = "mes"  # los reportes de ventas son diarios, semanales o mensuales
        per = periodo(nombre_periodo, eleccion.get("fecha"))
        if nombre in DE_LO_PASADO and per.dias[0] > datetime.now(LIMA).date():
            puedo = "el horario o cuándo se acaba cada combustible" if "horario" in disponibles \
                else "cuándo se acaba cada combustible"
            de = f"del {per.etiqueta[3:]}" if per.etiqueta.startswith("el ") else f"de {per.etiqueta}"
            # No se consultó nada: sale como un aviso, sin la marca de «datos del sistema».
            return base | {"herramienta": "fuera_de_alcance", "origen": "plantilla", "verificada": True, "datos": None,
                           "respuesta": f"Todavía no hay datos {de}: ese día aún no llega. De un día que viene puedo "
                                        f"decirte {puedo}."}
        if nombre in HERRAMIENTAS_ADMIN:
            resultado = disponibles[nombre](cliente, per, eleccion.get("trabajador"))
        elif nombre in HERRAMIENTAS_COMPROBANTE:
            resultado = disponibles[nombre](cliente, per, eleccion.get("comprobante"))
        elif nombre in HERRAMIENTAS_ELEMENTO:
            resultado = disponibles[nombre](cliente, per, eleccion.get("elemento"))
        elif nombre == "precios":
            resultado = disponibles[nombre](cliente, per, con_vigentes=not sin_sede)  # sin sede no hay precios vigentes
        elif nombre == "comparar_sedes":
            # De ms-central (GET /reportes/meses), con el token del dueño, aunque la pregunta nombre una sede.
            resultado = comparar_sedes(cliente, cuerpo.pregunta, comparadas, de)
        elif nombre == "que_hago":
            # pendientes.calcular, como la ruta de pendientes; en el centro, con los nombres de las sedes
            resultado = que_hago(cliente, de or None)
        elif nombre == "quiebre_de_stock" and config.SEDES:
            # En el centro sale de su copia: de toda la empresa, o de la sede nombrada.
            resultado = quiebre_de_la_empresa(cliente, per, sede or None, de)
        else:
            resultado = disponibles[nombre](cliente, per)
    except ErrorApi as error:
        raise HTTPException(error.estado, str(error)) from error
    finally:
        cliente.cerrar()

    # La estructura la arma siempre el código con los datos; el modelo, si redacta, aporta solo el resumen.
    base |= {"bloques": bloques_de(resultado), "resumen": None} \
        | ({"destino": resultado.destino} if resultado.destino else {})
    if resultado.solo_plantilla:
        return base | {"respuesta": resultado.plantilla, "origen": "plantilla", "verificada": True,
                       "datos": resultado.hechos}
    if al_tener_datos is not None:   # los datos ya están: salen antes de que el modelo redacte (4.32)
        al_tener_datos(base | {"respuesta": resultado.plantilla, "origen": "plantilla", "verificada": True,
                               "datos": resultado.hechos})
    try:
        redaccion = modelo.redactar(cuerpo.pregunta, resultado.hechos, persona)
    except modelo.ModeloNoDisponible:
        registro.warning("modelo no disponible: respondo con plantilla")
        retrospectiva.anotar("modelo_no_disponible", paso="redactar")
        return base | {"respuesta": resultado.plantilla, "origen": "plantilla", "verificada": True,
                       "datos": resultado.hechos}
    texto = redaccion.texto
    # En equipamiento los datos son códigos y conteos pequeños: tiene su propia verificación, más estricta.
    inventadas = (piezas_no_respaldadas(texto, resultado.hechos) if nombre in HERRAMIENTAS_ELEMENTO
                  else no_respaldados(texto, resultado.hechos, cuerpo.pregunta))
    if inventadas or not texto:
        registro.warning("redacción descartada; cifras sin respaldo: %s", sorted(map(str, inventadas)))
        retrospectiva.anotar("cifra_sin_respaldo" if inventadas else "texto_vacio", modelo=redaccion.modelo,
                             cifras=retrospectiva.legibles(inventadas), texto=texto)
        return base | {"respuesta": resultado.plantilla, "origen": "plantilla", "verificada": True,
                       "datos": resultado.hechos}
    # Sin estructura propia (un «no hubo ventas hoy») el bloque ya es esa frase: no se repite como resumen.
    return base | {"respuesta": texto, "resumen": texto if resultado.bloques else None, "origen": "modelo", "verificada": True,
                   "datos": resultado.hechos, "modelo": redaccion.modelo}

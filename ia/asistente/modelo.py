"""
El modelo de lenguaje (proveedores.py: la nube si está configurada, el local si no) solo hace dos cosas: elegir la consulta y redactar con los datos dados.
Temperatura 0 y sin "thinking": respuestas repetibles. La elección sale en JSON con esquema fijo.
"""
import json
import re
from datetime import datetime
from pathlib import Path

from . import config, conversacion, proveedores, retrospectiva
from .herramientas import (HERRAMIENTAS, HERRAMIENTAS_COMPROBANTE, HERRAMIENTAS_ELEMENTO, HERRAMIENTAS_PENDIENTES,
                           PERIODOS, en_el_centro, herramientas_de)

PROMPTS = Path(__file__).parent / "prompts"
# Lo que se puede elegir sin consultar nada: charlar (4.12, «conversación») o decir que eso no se responde.
SIN_DATOS = ("conversacion", "fuera_de_alcance")
ESQUEMA_ELECCION = {
    "type": "object",
    "properties": {
        "herramienta": {"type": "string", "enum": [*HERRAMIENTAS, *HERRAMIENTAS_COMPROBANTE, *HERRAMIENTAS_ELEMENTO,
                                                   *HERRAMIENTAS_PENDIENTES, *SIN_DATOS]},
        "periodo": {"type": "string", "enum": [p for p in PERIODOS if p != "quincena"]},
        "fecha": {"type": ["string", "null"]},
        "comprobante": {"type": ["string", "null"]},
        "elemento": {"type": ["string", "null"]},
    },
    "required": ["herramienta", "periodo", "fecha", "comprobante", "elemento"],
}


def esquema_de_eleccion(rol: str) -> dict:
    """
    El dueño elige entre las consultas comunes y, en el centro, también la comparación de las sedes; el administrador,
    además, las consultas del personal. Una consulta que el rol no tiene no entra al enum.
    """
    if rol != "ADMIN":
        if not en_el_centro():
            return ESQUEMA_ELECCION
        herramienta = {"type": "string", "enum": [*herramientas_de(rol), *SIN_DATOS]}
        return ESQUEMA_ELECCION | {"properties": ESQUEMA_ELECCION["properties"] | {"herramienta": herramienta}}
    propiedades = ESQUEMA_ELECCION["properties"] | {
        "herramienta": {"type": "string", "enum": [*herramientas_de("ADMIN"), *SIN_DATOS]},
        "periodo": {"type": "string", "enum": list(PERIODOS)},
        "trabajador": {"type": ["string", "null"]}}
    return {"type": "object", "properties": propiedades, "required": [*ESQUEMA_ELECCION["required"], "trabajador"]}


ModeloNoDisponible = proveedores.ModeloNoDisponible


def nombre_del_modelo() -> str:
    """El modelo al que se le habla primero: para el informe de evaluación."""
    return proveedores.descripcion()["principal"]


def _chat(sistema: str, usuario: str, formato: dict | None = None, solo_local: bool = False) -> proveedores.Respuesta:
    return proveedores.conversar(sistema, usuario, formato, solo_local=solo_local)


TEXTOS_OPCIONALES = ("fecha", "comprobante", "elemento", "trabajador")


def _valida(eleccion, esquema: dict) -> bool:
    """Un modelo sin esquema estricto puede devolver cualquier JSON: solo vale un objeto con los tipos esperados."""
    return (isinstance(eleccion, dict)
            and eleccion.get("herramienta") in esquema["properties"]["herramienta"]["enum"]
            and eleccion.get("periodo") in esquema["properties"]["periodo"]["enum"]
            and all(eleccion.get(campo) is None or isinstance(eleccion[campo], str) for campo in TEXTOS_OPCIONALES))


CAMPOS_DE_UN_TURNO = ("periodo", "fecha", "trabajador", "elemento", "comprobante")


def _con_historial(pregunta: str, historial: list[dict]) -> str:
    """La pregunta con los turnos anteriores delante: qué se preguntó y qué consulta se eligió. Sin cifras ni respuestas."""
    lineas = ["CONVERSACIÓN ANTERIOR:"]
    for numero, turno in enumerate(historial, 1):
        elegido = [f'consulta "{turno["herramienta"]}"']
        elegido += [f'{campo} "{turno[campo]}"' for campo in CAMPOS_DE_UN_TURNO if turno.get(campo)]
        lineas.append(f"{numero}. Preguntó: «{turno['pregunta']}» → {', '.join(elegido)}")
    return "\n".join(lineas) + f"\n\nPREGUNTA ACTUAL: {pregunta}"


def elegir(pregunta: str, rol: str = "DUENO", historial: list[dict] | None = None) -> dict:
    """
    Qué consulta responde la pregunta. Si la nube devuelve una elección que no vale se le pregunta al modelo local; si
    ningún modelo da una elección válida, se decide por palabras clave. El historial (los últimos turnos, ya validados
    por quien llama) solo ayuda a entender una pregunta de seguimiento; sin él, el modelo recibe la pregunta tal cual.
    """
    esquema = esquema_de_eleccion(rol)
    sistema = (PROMPTS / "elegir.md").read_text(encoding="utf-8")
    if rol == "ADMIN":
        sistema += "\n" + (PROMPTS / "elegir_admin.md").read_text(encoding="utf-8")
    elif "comparar_sedes" in esquema["properties"]["herramienta"]["enum"]:
        sistema += "\n" + (PROMPTS / "elegir_centro.md").read_text(encoding="utf-8")
    usuario = pregunta
    if historial:
        sistema += "\n" + (PROMPTS / "elegir_seguimiento.md").read_text(encoding="utf-8")
        usuario = _con_historial(pregunta, historial)
    for solo_local in (False, True):
        try:
            respuesta = _chat(sistema, usuario, esquema, solo_local)
        except ModeloNoDisponible:
            retrospectiva.anotar("modelo_no_disponible", paso="elegir")
            break  # ya se intentó con todos los modelos que había
        try:
            eleccion = json.loads(respuesta.texto)
        except ValueError:
            eleccion = None
        if _valida(eleccion, esquema):
            # «¿Qué tengo pendiente?» tomado por charla o por fuera de alcance: si las palabras dicen que pide sus
            # pendientes, ganan ellas. Nunca le quita la pregunta a una consulta con datos.
            if eleccion["herramienta"] in SIN_DATOS and _pide_que_hacer(pregunta.lower(), rol, sueltas=True):
                return _de_que_hago(rol)
            return eleccion | {"por": "modelo"}
        retrospectiva.anotar("eleccion_invalida", modelo=respuesta.modelo, texto=respuesta.texto)
        if solo_local or not config.nube_activa() or respuesta.modelo == config.MODELO:
            break  # quien respondió mal ya era el local
    retrospectiva.anotar("por_palabras")
    return elegir_por_palabras(pregunta, rol, historial)


# Sin modelo, el operador se toma de «venta(s) de Rosa Quispe» o «qué vendió Rosa» (hasta una palabra que no es nombre).
OPERADOR = re.compile(r"(?:ventas?|vendi[oó])\s+(?:de\s+|por\s+)?([a-záéíóúñ]+(?:\s+[a-záéíóúñ]+){0,3})")
NO_ES_NOMBRE = {"hoy", "ayer", "esta", "este", "el", "la", "los", "las", "del", "de", "en", "por", "con", "y", "que",
                "qué", "se", "semana", "mes", "quincena", "total", "cada", "operador", "operadores", "operario",
                "operarios", "medio", "tipo", "terminal", "isla", "combustible", "gasolina", "diesel", "diésel",
                "glp", "gnv", "gasohol", "regular", "premium", "galones"}
# Y de «inicio de sesión de Rosa», «sesiones de Rosa», «cuándo entró hoy Rosa», «ingresó Rosa», «se conectó Rosa».
SESION = re.compile(r"\b(?:sesi[oó]n(?:es)?|ingres[oó]|entr[oó]|conect[oó]|login)\s+(?:(?:de|del|hoy|ayer|a|al|la)\s+)*"
                    r"([a-záéíóúñ]+(?:\s+[a-záéíóúñ]+){0,3})")
# Un comprobante por su número: «F001-312», «b001-00000004». Se devuelve sin ceros: «F001-312».
COMPROBANTE = re.compile(r"\b([fb][a-z0-9]{3})\s*-\s*0*(\d{1,8})\b")
SUNAT = re.compile(r"sunat|comprobantes? (sin enviar|en cola|en duda|rechazad)|plazo de env|certificado digital")
# Precios (4.12). Lo inequívoco (pronóstico, próxima lista, Brent, alertas de precios, retenidos) se elige antes que
# ventas o merma; lo ambiguo («subió el precio», «dólar», «precios de la semana») solo si no es de ventas ni de merma.
PRECIOS_SEGURO = re.compile(r"pron[oó]stic|pr[oó]xima lista|petroper|\bbrent\b|retuv|retenid|alertas? de precio")
PRECIOS_AMBIGUO = re.compile(r"\b(?:sub|baj)\w*\s+(?:el\s+|los\s+)?precios?\b|\bprecios?\s+(?:sube|baja|subi|baj)"
                             r"|\bd[oó]lar\b|\bprecios?\b")
NO_ES_NOMBRE |= {"a", "al", "su", "sesion", "sesión", "hora", "tarde", "temprano", "doble", "trabajar"}
# Quiebre de stock (4.12): cuándo se acaba un combustible o cuándo pedir. Va antes que todo: «pronóstico de consumo»
# no es de precios y «¿cuántos días me queda?» no es el nivel de hoy.
QUIEBRE = re.compile(r"cu[aá]ndo\s+(?:se\s+)?(?:me\s+)?(?:va\s+a\s+)?acab|se\s+(?:va\s+a\s+)?acabar|quedar(?:me|se)?\s+sin"
                     r"|quedo\s+sin|cu[aá]ndo\s+(?:debo|tengo\s+que|hay\s+que|toca|conviene)\s+pedir"
                     r"|cu[aá]ntos\s+d[ií]as\s+(?:me\s+|le\s+)?(?:dura|alcanza|queda)|quiebre"
                     r"|pron[oó]stico\s+de\s+(?:consumo|stock|inventario)|consumo\s+(?:esperado|pronosticado)")


# Sin un combustible o un tanque en la pregunta no es un quiebre de stock («¿cuándo se acaba el certificado?», «¿cuándo
# acaba el turno?»). Y en pasado («se acabó») no es un pronóstico.
DE_COMBUSTIBLE = re.compile(r"combustible|tanques?\b|regular|premium|di[eé]sel|\bglp\b|\bgnv\b|gasohol|gasolina|cisterna"
                            r"|stock|inventario")
EN_PASADO = re.compile(r"acab[oó]\b|acabaron|qued[eé] sin|quedamos sin")


# Terminales ahora (4.12): «terminal» con una palabra de estado («abierta», «activas», «ocupadas», «libres»), «¿qué
# terminales…?», o quién está trabajando ahora. «Terminal» sola no basta: «cuánto vendió la terminal 11» es de ventas.
# Va después de las consultas con un operador nombrado y solo vale para hoy: de ayer no hay un «ahora».
TERMINALES = re.compile(
    r"\bterminal(?:es)?\b.*\b(?:abiert[ao]s?|activ[ao]s?|ocupad[ao]s?|libres?|disponibles?|desactivad[ao]s?|en uso"
    r"|funcionando|trabajando|ahora|sin equipo|sin activar)\b"
    r"|\b(?:qu[eé]|cu[aá]les|cu[aá]ntas)\s+terminales\b|\balguna\s+terminal\b|\bestado\s+de\s+(?:las|cada)\s+terminal"
    r"|\bqui[eé]n(?:es)?\s+(?:est[aá]n?\s+)?(?:trabaj\w+|atiend\w+|atend\w+|despach\w+)\s+(?:ahora|ahorita|en\s+este\s+momento)"
    r"|\bqui[eé]n(?:es)?\s+est[aá]n?\s+(?:trabajando|atendiendo|despachando|en\s+(?:la|las|una)\s+(?:terminal(?:es)?|islas?|playa))"
    r"(?!\s+(?:de\s+)?ma[ñn]ana)")


# Comparar las sedes (4.22), solo para el dueño en el centro: «compara las sedes», «¿qué sede vendió más?», «ranking de
# sedes», «compara E01 y E02» (dos códigos de IA_SEDES). «Compara con el mes pasado», de una sola sede, sigue siendo de
# ventas: hace falta hablar de sedes en plural, de «qué sede» o nombrar dos.
COMPARAR_SEDES = re.compile(
    r"\bcompar\w*\b.*\b(?:sedes|grifos|estaciones|locales|sucursales)\b"
    r"|\b(?:sedes|grifos|estaciones|locales|sucursales)\b.*\bcompar\w*"
    r"|\b(?:qu[eé]|cu[aá]l|cu[aá]les)\s+(?:sedes?|grifos?|estaci[oó]n|estaciones|locale?s?|sucursal(?:es)?)\b"
    r".*\b(?:m[aá]s|menos|mejor|peor)\b"
    r"|\branking\b.*\b(?:sedes|grifos|estaciones|locales)\b|\b(?:sedes?|grifos?|estaci[oó]n|estaciones)\s+(?:que\s+)?(?:m[aá]s|menos)\s+(?:vend|factur|recaud)"
    r"|\b(?:todas\s+las\s+sedes|cada\s+sede)\b.*\b(?:meses|a[ñn]o|mes\s+a\s+mes|por\s+mes)\b"
    r"|\b(?:meses|a[ñn]o|mes\s+a\s+mes|por\s+mes)\b.*\b(?:todas\s+las\s+sedes|cada\s+sede)\b")


# Comparar sedes es de ventas: «compara los precios de las sedes» o «¿qué sede tiene más merma?» siguen con su consulta.
DE_OTRO_TEMA = re.compile(r"precio|merma|p[eé]rdid|fuga|robo|hurto|evapora|stock|tanque|nivel|capacidad|\bcajas?\b|cuadr"
                          r"|arqueo|sunat|comprobante|boleta|manguera|surtidor|\bislas?\b|pron[oó]stic|petroper")


def _compara_sedes(texto: str, rol: str) -> bool:
    if "comparar_sedes" not in herramientas_de(rol) or DE_OTRO_TEMA.search(texto):
        return False
    if COMPARAR_SEDES.search(texto):
        return True
    # «compara E01 y E02»: dos códigos de sede en una pregunta de comparar o de quién vendió más.
    codigos = [c for c in config.SEDES if re.search(rf"\b{re.escape(c.lower())}\b", texto)]
    return len(codigos) >= 2 and bool(re.search(r"compar|\bvs\b|frente|m[aá]s|menos|vend|venta", texto))


# Qué hago ahora (4.28): «¿qué hago ahora?», «¿qué me recomiendas revisar hoy?», «¿por dónde empiezo?», «¿qué falta
# resolver?». Estas frases van antes que las demás reglas («¿qué falta…?» no es de faltas del personal); las palabras
# sueltas (QUE_HAGO_SUELTO: «¿qué tengo pendiente?», «¿hay algo urgente que atender?») solo cuentan si ninguna otra
# consulta reconoció la pregunta: «¿el B001-45 está pendiente?» sigue en SUNAT y «¿hay anomalías pendientes?» en merma.
# Nunca con un tema en la pregunta: «¿qué hago si la caja no cuadra?» sigue en cajas o en el tutorial.
QUE_HAGO = re.compile(
    r"\bqu[eé]\s+(?:hago|hacemos|debo\s+hacer|tengo\s+que\s+hacer|hay\s+que\s+hacer|me\s+toca(?:\s+hacer)?)\b"
    r"(?!\s+(?:si|cuando|con|para|en\s+caso)\b)"
    r"|\brecomiend\w*\s+(?:revisar|atender|hacer|ver|mirar)\b"
    r"|\bpor\s+d[oó]nde\s+(?:empiezo|comienzo|arranco|empezamos|comenzamos|empezar|comenzar|arrancar)\b"
    r"|\bqu[eé]\s+(?:me\s+|nos\s+)?(?:falta|queda)\s+(?:por\s+)?(?:resolver|atender|revisar|hacer|arreglar|solucionar)\b"
    r"|\bqu[eé]\s+(?:hay\s+que|tengo\s+que|debo|deber[ií]a)\s+(?:atender|resolver|revisar)\b")
QUE_HAGO_SUELTO = re.compile(r"\bpendientes?\b|\burgen(?:te|tes|cia|cias)\b|\bprioridad(?:es)?\b|\bsin\s+resolver\b")
# Un tema de otra consulta (o «mañana»: los pendientes son de ahora) en la pregunta: no es «qué hago».
NO_ES_QUE_HAGO = re.compile(
    r"vend|venta|ingres|factur|cobr|gal[oó]n|recaud|merma|p[eé]rdid|fuga|robo|hurto|evapora|tanque|stock|nivel"
    r"|capacidad|combustible|cisterna|\bcajas?\b|cuadr|arqueo|sunat|comprobante|boleta|precio|terminal|horario|turno"
    r"|asistencia|tardanza|\bfalt[oó]\b|descans|manguera|surtidor|\bislas?\b|sesi[oó]n|operador|pron[oó]stic|petroper"
    r"|ma[ñn]ana")


def _pide_que_hacer(texto: str, rol: str, sueltas: bool = False) -> bool:
    """Si pide sus pendientes: por una frase («¿qué hago ahora?») o, con «sueltas», también por una palabra suelta."""
    return ("que_hago" in herramientas_de(rol)
            and bool(QUE_HAGO.search(texto) or (sueltas and QUE_HAGO_SUELTO.search(texto)))
            and not NO_ES_QUE_HAGO.search(texto))


def _de_que_hago(rol: str) -> dict:
    eleccion = {"herramienta": "que_hago", "periodo": "hoy", "fecha": None, "por": "palabras"}
    return eleccion | {"trabajador": None} if rol == "ADMIN" else eleccion


def _de_quiebre(periodo: str, rol: str) -> dict:
    eleccion = {"herramienta": "quiebre_de_stock", "periodo": "mes" if periodo == "quincena" and rol != "ADMIN"
                else periodo, "fecha": None, "por": "palabras"}
    return eleccion | {"trabajador": None} if rol == "ADMIN" else eleccion


# Equipamiento (4.12): un código de la playa («M-8-6», «S2-I6», «P-R-2», «I-03»), una pieza descrita con su isla
# («manguera 7 de la isla 1»), «isla 2» o «cuántas mangueras hay». Se elige después del personal, SUNAT y precios, y
# solo si la pregunta no trae palabras de ventas, merma, niveles o personal: «cuánto vendió la M-1-1» es de ventas.
PIEZA_CON_CODIGO = re.compile(r"\b(m-\d+-\d+|s\d-i\d+|[a-z]-r-\d+|i-0?(?:[1-9]|1\d|20))\b")
PIEZA_DESCRITA = re.compile(r"\b((?:manguera|surtidor)\s+\d+\s+(?:de\s+)?(?:la\s+)?isla\s+\d+)\b")
ISLA_NOMBRADA = re.compile(r"\b(isla\s+\d+)\b")
RESUMEN_DE_PIEZAS = re.compile(r"cu[aá]nt[oa]s\s+(?:mangueras|surtidores|islas|ramales|tanques)\b|equipamiento"
                               r"|ramales?\s+libres?")
OTRA_CONSULTA = re.compile(r"\bcu[aá]nto\b|vendi[oó]|\bventas?\b|vendid|ingres|factur|cobr|gal[oó]n|recaud|medio de pago"
                           r"|despach|operari|merma|p[eé]rdid|fuga|robo|hurto|evapora|anomal|descalibr|faltante"
                           r"|stock|nivel|queda|capacidad|cr[ií]tic|m[ií]nim|trabaj|sesi[oó]n|asistencia|falt[oó]|tard")


def _de_equipamiento(elemento: str | None, periodo: str, rol: str) -> dict:
    eleccion = {"herramienta": "equipamiento", "periodo": "mes" if periodo == "quincena" and rol != "ADMIN" else periodo,
                "fecha": None, "elemento": elemento, "por": "palabras"}
    return eleccion | {"trabajador": None} if rol == "ADMIN" else eleccion


def _operador_nombrado(texto: str, patron: re.Pattern = OPERADOR) -> str | None:
    encontrado = patron.search(texto)
    palabras = []
    for palabra in encontrado.group(1).split() if encontrado else []:
        if palabra in NO_ES_NOMBRE:
            break
        palabras.append(palabra)
    return " ".join(palabras).title() or None


# Una pregunta de seguimiento: empieza por «y», «entonces», «ahora»…, o trae solo un periodo («ayer»). Sin modelo solo
# se sigue la conversación con estas; lo demás que no es del grifo sigue fuera de alcance.
SEGUIMIENTO = re.compile(r"^\W*(?:y|e|o|entonces|ahora|tambi[eé]n|pero|eso|esa|ese)\b")
CON_PERIODO = re.compile(r"\bhoy\b|\bayer\b|semana|\bmes\b|quincena")


def elegir_por_palabras(pregunta: str, rol: str = "DUENO", historial: list[dict] | None = None) -> dict:
    eleccion = _por_palabras(pregunta, rol)
    texto = pregunta.lower().strip()
    if (eleccion["herramienta"] != "fuera_de_alcance" or not historial
            or not (SEGUIMIENTO.search(texto) or CON_PERIODO.search(texto))):
        return eleccion  # «ok» o «no entiendo» no repiten la consulta anterior
    anterior = historial[-1]
    periodo = eleccion["periodo"] if CON_PERIODO.search(texto) else anterior.get("periodo") or "hoy"
    seguida = {"herramienta": anterior["herramienta"], "periodo": periodo,
               "fecha": anterior.get("fecha") if periodo == "fecha" else None, "por": "palabras"}
    for campo in ("comprobante", "elemento"):
        if anterior.get(campo):
            seguida[campo] = anterior[campo]
    return seguida | {"trabajador": anterior.get("trabajador")} if rol == "ADMIN" else seguida


DE_CAJAS = re.compile(r"\bcajas?\b|cuadr|arqueo|sobrante")
NO_ES_DE_CAJAS = re.compile(r"merma|fuga|tanque|vend|venta|sesi[oó]n|abri[oó]|abiert")


def _por_palabras(pregunta: str, rol: str = "DUENO") -> dict:
    texto = pregunta.lower()
    periodo = ("quincena" if rol == "ADMIN" and "quincena" in texto else "ayer" if re.search(r"\bayer\b", texto)
               else "semana" if "semana" in texto else "mes" if re.search(r"\bmes\b", texto) else "hoy")
    if (QUIEBRE.search(texto) and DE_COMBUSTIBLE.search(texto) and not EN_PASADO.search(texto)
            and not COMPROBANTE.search(texto) and not SUNAT.search(texto)):
        return _de_quiebre(periodo, rol)
    # El rango de meses lo saca la consulta de la pregunta: el periodo de la elección no aplica.
    if _compara_sedes(texto, rol):
        return {"herramienta": "comparar_sedes", "periodo": "hoy", "fecha": None, "por": "palabras"}
    # Las frases de los pendientes van antes que el personal: «¿qué falta resolver?» no es una pregunta de faltas.
    if _pide_que_hacer(texto, rol):
        return _de_que_hago(rol)
    # Las cajas van antes que el personal: «faltantes al cerrar su caja» no es una pregunta de faltas.
    if DE_CAJAS.search(texto) and not NO_ES_DE_CAJAS.search(texto):
        eleccion = {"herramienta": "cajas", "periodo": "mes" if periodo == "quincena" else periodo, "fecha": None,
                    "por": "palabras"}
        return eleccion | {"trabajador": None} if rol == "ADMIN" else eleccion
    if rol == "ADMIN":
        if operador := _operador_nombrado(texto):
            return {"herramienta": "ventas_operador", "periodo": periodo, "fecha": None, "trabajador": operador,
                    "por": "palabras"}
        if re.search(r"anomal\w* del personal|sesi[oó]n doble|sin cierre|cerr[oó] sol|descanso", texto):
            return {"herramienta": "anomalias", "periodo": periodo, "fecha": None, "trabajador": None, "por": "palabras"}
        if operador := _operador_nombrado(texto, SESION):
            return {"herramienta": "sesiones_operador", "periodo": periodo, "fecha": None, "trabajador": operador,
                    "por": "palabras"}
        if periodo == "hoy" and TERMINALES.search(texto):
            return {"herramienta": "terminales", "periodo": "hoy", "fecha": None, "trabajador": None, "por": "palabras"}
        if re.search(r"horario|programad|turno le toca|qu[eé] turno|descansa", texto):
            return {"herramienta": "horario", "periodo": periodo, "fecha": None, "trabajador": None, "por": "palabras"}
        if re.search(r"asistencia|falt[oóa]|tardanza|tarde|horas|extra|puntual|destacad|quincena|trabaj", texto):
            return {"herramienta": "asistencia", "periodo": periodo, "fecha": None, "trabajador": None,
                    "por": "palabras"}
    numero = COMPROBANTE.search(texto)
    if numero or SUNAT.search(texto):
        eleccion = {"herramienta": "envios_sunat", "periodo": periodo, "fecha": None,
                    "comprobante": f"{numero.group(1).upper()}-{int(numero.group(2))}" if numero else None,
                    "por": "palabras"}
        return eleccion | {"trabajador": None} if rol == "ADMIN" else eleccion
    if PRECIOS_SEGURO.search(texto):
        return _de_precios(periodo, rol)
    if periodo == "quincena":
        periodo = "mes"
    if not OTRA_CONSULTA.search(texto):
        if pieza := PIEZA_DESCRITA.search(texto):
            return _de_equipamiento(pieza.group(1), periodo, rol)
        if pieza := PIEZA_CON_CODIGO.search(texto):
            return _de_equipamiento(pieza.group(1).upper(), periodo, rol)
        if isla := ISLA_NOMBRADA.search(texto):
            return _de_equipamiento(isla.group(1), periodo, rol)
        if RESUMEN_DE_PIEZAS.search(texto):
            return _de_equipamiento(None, periodo, rol)
    if re.search(r"merma|p[eé]rdid|fuga|robo|hurto|evapora|anomal|descalibr|faltante", texto):
        herramienta = "merma"
    elif re.search(r"tanque|stock|nivel|queda|capacidad", texto):
        herramienta = "tanques"
    elif re.search(r"vend|venta|ingres|factur|cobr|gal[oó]n|recaud|operari|medio de pago", texto):
        herramienta = "ventas"
    elif PRECIOS_AMBIGUO.search(texto):
        return _de_precios(periodo, rol)
    elif _pide_que_hacer(texto, rol, sueltas=True):
        # «pendiente», «urgente», «prioridades» sueltas: solo si nada más reconoció la pregunta
        return _de_que_hago(rol)
    else:
        # Un saludo o un «gracias» sin nada que consultar es conversación; con una consulta, ya se eligió arriba.
        herramienta = "conversacion" if conversacion.tipo_de(pregunta) else "fuera_de_alcance"
    return {"herramienta": herramienta, "periodo": periodo, "fecha": None, "por": "palabras"}


def _de_precios(periodo: str, rol: str) -> dict:
    eleccion = {"herramienta": "precios", "periodo": "mes" if periodo == "quincena" and rol != "ADMIN" else periodo,
                "fecha": None, "por": "palabras"}
    return eleccion | {"trabajador": None} if rol == "ADMIN" else eleccion


def redactar(pregunta: str, hechos: dict, nombre: str | None = None) -> proveedores.Respuesta:
    """La redacción y el modelo que la escribió. Solo ve la pregunta, los datos de este turno y cómo se llama quien pregunta."""
    datos = json.dumps(hechos, ensure_ascii=False, indent=1, default=str)
    usuario = f"PREGUNTA: {pregunta}\n\nDATOS:\n{datos}"
    if nombre:
        usuario += f"\n\nNOMBRE: {nombre}"
    return _chat((PROMPTS / "redactar.md").read_text(encoding="utf-8"), usuario)


def avisar(hechos: dict) -> proveedores.Respuesta:
    """
    La redacción de un aviso por iniciativa (4.28): solo ve los hechos de ese aviso. No recibe el nombre de quien lo
    lee: un modelo pequeño lo confundía con la persona de la que trata el aviso. Quien llama verifica el texto.
    """
    datos = json.dumps(hechos, ensure_ascii=False, indent=1, default=str)
    return _chat((PROMPTS / "avisar.md").read_text(encoding="utf-8"), f"DATOS:\n{datos}")


def conversar(pregunta: str, nombre: str | None, rol: str, ahora: datetime) -> proveedores.Respuesta:
    """Un saludo, un «gracias» o un «¿qué puedes hacer?»: sin datos. Quien llama comprueba que no traiga cifras."""
    usuario = f"NOMBRE: {nombre or 'no se sabe'}\nMOMENTO: {conversacion.momento(ahora)}\nMENSAJE: {pregunta}"
    return _chat((PROMPTS / "conversar.md").read_text(encoding="utf-8"), usuario)

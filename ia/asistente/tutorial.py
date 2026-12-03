"""
El tutorial del panel (docs/v2/backend.md 4.31): cuando el administrador pregunta cómo se hace algo («¿cómo cierro una
caja?»), el asistente responde con una guía corta, paso a paso, y el botón para ir a esa sección.

Cada guía dice de qué rol es (`roles`): quien pregunta recibe solo las de su rol, que sale de su token. Cambiar un precio
y bloquear una estación son decisiones del dueño: el administrador no las ve en la lista y, si las pide, se le dice
quién las hace, sin darle los pasos.

Las guías están escritas aquí, en código: el modelo no las redacta ni las elige. Si las redactara podría nombrar un
botón que no existe. Qué guía corresponde lo deciden palabras de la pregunta; una pregunta que no es de «cómo se hace»
sigue su camino normal. Los nombres entre «» son los que se leen en el panel (front/panel): si una pantalla cambia un
rótulo, se cambia aquí.
"""
import re
import unicodedata
from dataclasses import dataclass

from . import conversacion

LISTA = "¿Qué guías tienes?"


@dataclass(frozen=True)
class Guia:
    clave: str
    titulo: str
    pregunta: str                      # con qué pregunta se abre desde un botón
    destino: str                       # la sección del panel (un nombre, no una ruta)
    pasos: tuple[str, ...]
    nota: str | None
    # Se reconoce si la pregunta trae una palabra de cada grupo (ya sin tildes y en minúsculas).
    palabras: tuple[tuple[str, ...], ...]
    # Quién puede recibirla: el rol del token de quien pregunta. Las del dueño no se le ofrecen al administrador.
    roles: tuple[str, ...] = ("ADMIN",)


GUIAS = (
    Guia("cerrar_caja", "Contar y cerrar una caja", "¿Cómo cierro una caja?", "cajas",
         ("Entra a «Turnos y cajas». La pestaña «Por cerrar» muestra las cajas que los operadores ya entregaron.",
          "Abre la caja del operador.",
          "En «Contar y cerrar la caja», escribe el «Efectivo contado (S/)» y, si hace falta, una «Observación».",
          "Toca «Cerrar caja»."),
         "El sistema calcula la diferencia contra lo esperado. Las cajas ya cerradas se ven en la pestaña «Cerradas», por fecha.",
         (("cierro", "cerrar", "cierra ", "cuento", "contar", "cuadro", "cuadrar"), ("caja",))),
    Guia("cambiar_precio", "Cambiar el precio de un combustible", "¿Cómo cambio el precio de un combustible?", "combustibles",
         ("Entra a «Combustibles».",
          "Abre el producto al que le vas a cambiar el precio.",
          "Toca «Cambiar precio» y escribe el «Nuevo precio (S/)».",
          "Toca «Guardar precio»."),
         "El precio anterior queda en el historial y las ventas ya hechas no cambian. Si el precio lo publica el centro, "
         "no se cambia desde aquí.",
         (("cambio", "cambiar", "cambia ", "actualizo", "actualizar", "subo", "subir", "bajo ", "bajar", "modifico", "modificar"),
          ("precio",)), roles=("DUENO",)),
    Guia("aprobar_ingreso", "Aprobar el ingreso de un operador", "¿Cómo apruebo el ingreso de un operador?", "solicitudes",
         ("Entra a «Solicitudes de ingreso».",
          "En «Ingresos por aprobar» está cada operador que espera, con su terminal y desde cuándo.",
          "Toca «Aprobar» o «Rechazar». Al rechazar puedes escribir un motivo, que verá quien pidió el ingreso."),
         "PetroIA también te avisa cuando un operador pide ingresar: tocar ese aviso te trae a esta pantalla.",
         (("apruebo", "aprobar", "aprueba", "acepto", "aceptar", "rechazo", "rechazar", "autorizo", "autorizar"),
          ("ingreso", "operador", "solicitud"))),
    Guia("activar_equipo", "Activar un equipo en una terminal", "¿Cómo activo un equipo nuevo?", "solicitudes",
         ("En la tableta o computadora nueva, abre la terminal y pide la activación.",
          "En el panel, entra a «Solicitudes de ingreso» y busca el equipo en «Equipos que piden activarse».",
          "En «Asignar terminal», elige la terminal de ese equipo y apruébalo.",
          "Entrega al personal el «Código de activación» que aparece, para que lo escriba en el equipo."),
         "Cada terminal trabaja con un solo equipo. Para cambiarlo, abre la terminal en «Terminales» y usa «Desvincular equipo».",
         (("activo", "activar", "activa ", "registro", "registrar", "vinculo", "vincular", "agrego", "agregar", "apruebo", "aprobar"),
          ("equipo", "tablet", "tableta", "dispositivo", "ipad"))),
    Guia("programar_turnos", "Programar los turnos de la semana", "¿Cómo programo los turnos?", "programacion",
         ("Entra a «Programación» y ubica la semana que vas a programar.",
          "Con «Agregar trabajador» sumas a quien falte en la cuadrícula.",
          "Marca el turno de cada día, o «Descanso».",
          "Toca «Guardar programación»."),
         "«Copiar semana anterior» repite la programación pasada. Solo se programa a quien tiene una cuenta de operador "
         "activa: sus horas se marcan al ingresar con su PIN en la terminal.",
         (("programo", "programar", "programa ", "asigno", "asignar", "armo", "armar", "organizo", "organizar", "pongo", "poner"),
          ("turno", "horario", "programacion", "descanso"))),
    Guia("nuevo_trabajador", "Registrar a un trabajador", "¿Cómo registro a un trabajador?", "personal",
         ("Entra a «Personal».",
          "Toca «Nuevo trabajador», completa sus datos y guarda.",
          "Para que pueda ingresar a una terminal, toca «Nueva cuenta» y créale su cuenta de operador.",
          "Luego prográmale sus turnos en «Programación»."),
         "Sin una cuenta de operador activa, la persona no marca horas ni aparece para programarle turnos.",
         (("registro", "registrar", "registra ", "agrego", "agregar", "creo ", "crear", "contrato", "contratar", "ingreso ", "ingresar"),
          ("trabajador", "empleado", "personal", "playero", "grifero"))),
    Guia("bloquear_estacion", "Bloquear una estación por una emergencia", "¿Cómo bloqueo una estación?", "estaciones",
         ("Entra a «Estaciones».",
          "En la estación, toca «Bloqueo de emergencia».",
          "Escribe el motivo (una fuga, un corte de luz, una inspección) y toca «Bloquear estación».",
          "Cuando pase la emergencia, toca «Desbloquear» y confirma con «Sí, desbloquear»."),
         "Mientras dure el bloqueo, la estación no vende ni abre cajas.",
         (("bloqueo", "bloquear", "bloquea ", "desbloqueo", "desbloquear", "cierro", "cerrar", "paro", "parar", "detengo", "detener"),
          ("estacion",)), roles=("DUENO",)),
    Guia("sacar_operador", "Sacar a un operador de una terminal", "¿Cómo saco a un operador de una terminal?", "terminales",
         ("Entra a «Terminales» y abre la terminal.",
          "En «Ahora trabajando» verás quién está en ella.",
          "Toca «Sacar al operador» y confirma con «Sí, sacar al operador»."),
         "Eso cierra su sesión en esa terminal. Para que nadie pueda usarla, toca «Desactivar».",
         (("saco", "sacar", "saca ", "cierro", "cerrar", "desconecto", "desconectar", "boto", "botar", "quito", "quitar"),
          ("operador", "sesion"), ("terminal",))),
    Guia("descargar_reporte", "Descargar un reporte", "¿Cómo descargo un reporte?", "reportes",
         ("Entra a «Reportes».",
          "Elige el período: verás ventas, combustible, cajas y comprobantes, comparados con el período anterior.",
          "Toca «Descargar CSV» para llevarlo a una hoja de cálculo."),
         "Los comprobantes de un día se descargan desde «Comprobantes», con «Descargar CSV del día».",
         (("descargo", "descargar", "descarga ", "exporto", "exportar", "saco", "sacar", "bajo ", "bajar", "genero", "generar"),
          ("reporte", "csv", "excel", "informe"))),
)

# Cómo empieza quien pregunta cómo se hace algo. «¿Cómo van las ventas?» no entra: no trae una guía reconocible.
COMO_SE_HACE = re.compile(r"\b(?:como|donde|pasos|ensena\w*|explica\w*|quiero|necesito|ayuda\w*|guia\w*)\b")
# Pide las guías, sin nombrar una.
PIDE_LA_LISTA = re.compile(r"\b(?:tutorial\w*|guias?|capacita\w*|manual)\b|\b(?:usar?|uso|utilizo|utilizar|manejo|manejar|aprend\w+)\b"
                           r".*\b(?:sistema|panel|programa|plataforma)\b")


def _plano(texto: str) -> str:
    sin_tildes = "".join(c for c in unicodedata.normalize("NFD", texto.lower()) if unicodedata.category(c) != "Mn")
    return " ".join(re.sub(r"[^a-z0-9ñ ]", " ", sin_tildes).split()) + " "


def guia_de(pregunta: str) -> Guia | None:
    """La guía que responde la pregunta, o None. Si encajan varias, la que pide más palabras (la más específica)."""
    texto = _plano(pregunta)
    if not COMO_SE_HACE.search(texto):
        return None
    encajan = [g for g in GUIAS if all(any(p in texto for p in grupo) for grupo in g.palabras)]
    return max(encajan, key=lambda g: len(g.palabras), default=None)


def _de_una_guia(guia: Guia) -> dict:
    pasos = [f"{n}. {paso}" for n, paso in enumerate(guia.pasos, start=1)]
    return {"respuesta": " ".join([f"{guia.titulo}.", *pasos, guia.nota or ""]).strip(),
            "bloques": [{"titulo": guia.titulo, "grupos": [{"titulo": None, "renglones": pasos}], "nota": guia.nota}],
            # «guia» le dice al panel que esto es una guía y cuál: la pinta con su icono y sus pasos en línea de tiempo.
            "guia": guia.clave, "destino": guia.destino,
            "sugerencias": [{"texto": "Ver otras guías", "pregunta": LISTA}]}


def _la_lista(rol: str) -> dict:
    texto = "Puedo guiarte paso a paso en estas tareas del panel. Elige una, o pregúntame «¿cómo…?» con tus palabras."
    return {"respuesta": texto, "bloques": conversacion.bloques(texto),
            # cada guía con su sección y cuántos pasos tiene: el panel la pinta como tarjeta, agrupada por área del menú
            "sugerencias": [{"texto": g.titulo, "pregunta": g.pregunta, "guia": g.clave, "destino": g.destino,
                             "pasos": len(g.pasos)} for g in guias_de(rol)]}


def guias_de(rol: str) -> list[Guia]:
    """Las guías que le corresponden a ese rol, en su orden."""
    return [g for g in GUIAS if rol in g.roles]


# Con la preposición puesta: «le corresponde al dueño», no «a el dueño».
A_QUIEN = {"DUENO": "al dueño", "ADMIN": "al administrador de la sede"}


def _de_otro_rol(guia: Guia) -> dict:
    """Pidió una guía que no es de su rol: se le dice quién lo hace, sin los pasos ni el botón a esa sección."""
    quien = " o ".join(A_QUIEN.get(r, f"a {r}") for r in guia.roles)
    texto = f"«{guia.titulo}» no se hace desde tu cuenta: le corresponde {quien}. Si hace falta, avísale."
    return {"respuesta": texto, "bloques": conversacion.bloques(texto),
            "sugerencias": [{"texto": "Ver otras guías", "pregunta": LISTA}]}


def responder(pregunta: str, rol: str = "ADMIN") -> dict | None:
    """La guía pedida o la lista de guías de ese rol, lista para entregar; None si la pregunta no es del tutorial."""
    guia = guia_de(pregunta)
    if guia is None and not PIDE_LA_LISTA.search(_plano(pregunta)):
        return None
    if guia is None:
        cuerpo = _la_lista(rol)
    else:
        cuerpo = _de_una_guia(guia) if rol in guia.roles else _de_otro_rol(guia)
    return {"origen": "plantilla", "verificada": True, "datos": None, "resumen": None} | cuerpo

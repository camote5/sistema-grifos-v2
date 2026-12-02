"""Configuración del asistente por variables de entorno (.env.example). Sin secretos: usa el token de quien pregunta."""
import os
from decimal import Decimal

API_URL = os.getenv("API_URL", "http://localhost:8081").rstrip("/")


def _sedes(texto: str) -> dict[str, str]:
    """«E01=http://api-demo:8081,E02=http://api-e02:8081» → {código: URL de la API de esa sede}."""
    sedes = {}
    for par in texto.split(","):
        codigo, _, url = par.strip().partition("=")
        if codigo.strip() and url.strip():
            sedes[codigo.strip().upper()] = url.strip().rstrip("/")
    return sedes


# Solo en el centro (docs/v2/backend.md 4.22): la API de cada sede. Con esto el dueño elige de qué sede pregunta
# («sede» en la petición) y API_URL no se usa. Vacío: el asistente es el de una sede y pregunta a API_URL.
SEDES = _sedes(os.getenv("IA_SEDES", ""))
# Solo en el centro: la URL del centro (ms-central), de donde el asistente lee el panorama de precios (4.17), porque
# la API de una sede no lo tiene. Vacío: se lee de la misma URL que las demás consultas.
CENTRO_URL = os.getenv("IA_CENTRO_URL", "").strip().rstrip("/")
OLLAMA_URL = os.getenv("OLLAMA_URL", "http://127.0.0.1:11434").rstrip("/")
MODELO = os.getenv("IA_MODELO", "qwen3.5:9b")
# Modelo en la nube, opcional (docs/v2/backend.md 4.12): un proveedor compatible con la API de OpenAI, por ejemplo
# IA_NUBE_URL=https://api.groq.com/openai/v1. Con los tres definidos es el principal y el local queda de respaldo.
# Con la nube, la pregunta y los datos con que se redacta salen a un tercero. La clave nunca va al repositorio.
NUBE_URL = os.getenv("IA_NUBE_URL", "").strip().rstrip("/")
NUBE_CLAVE = os.getenv("IA_NUBE_CLAVE", "").strip()
NUBE_MODELO = os.getenv("IA_NUBE_MODELO", "").strip()
NUBE_TIEMPO = float(os.getenv("IA_NUBE_TIEMPO", "20"))        # segundos; pasado ese tiempo responde el local
NUBE_PAUSA = float(os.getenv("IA_NUBE_PAUSA", "60"))          # tras un fallo, segundos sin volver a llamar a la nube


def nube_activa() -> bool:
    return bool(NUBE_URL and NUBE_CLAVE and NUBE_MODELO)


# La analítica de la sede (docs/v2/backend.md 4.16), de donde sale el pronóstico de consumo de los tanques. Vacío: la
# consulta «quiebre_de_stock» responde que el pronóstico no está disponible.
ANALITICA_URL = os.getenv("IA_ANALITICA_URL", "").strip().rstrip("/")
# El archivo del historial de conversaciones (docs/v2/backend.md 4.12), sobre un volumen de la máquina. Vacío: no se
# guarda historial.
HISTORIAL = os.getenv("IA_HISTORIAL", "").strip()
# El archivo de la retrospectiva (docs/v2/backend.md 4.30): los tropiezos del asistente, para quien lo mantiene. Vacío:
# no se guardan.
RETROSPECTIVA = os.getenv("IA_RETROSPECTIVA", "").strip()
# Avisos por iniciativa (docs/v2/backend.md 4.28). La revisión la pide el panel o la app; la revisión real se hace como
# mucho cada IA_AVISOS_CADA_HORAS por persona, con IA_AVISOS_TOPE avisos por vez. Un problema ya avisado que sigue igual
# se recuerda pasados IA_AVISOS_RECORDAR_DIAS.
AVISOS_CADA_HORAS = float(os.getenv("IA_AVISOS_CADA_HORAS") or "6")
AVISOS_TOPE = int(os.getenv("IA_AVISOS_TOPE") or "3")
AVISOS_RECORDAR_DIAS = int(os.getenv("IA_AVISOS_RECORDAR_DIAS") or "14")
# Lo urgente (comprobantes sin entregar a SUNAT, ventas parecidas) se recuerda antes: pasados estos días.
AVISOS_RECORDAR_DIAS_URGENTE = int(os.getenv("IA_AVISOS_RECORDAR_DIAS_URGENTE") or "1")
# SUNAT: horas en cola desde las que ya es un problema; días para que venza el certificado digital (aviso, urgente).
AVISOS_SUNAT_HORAS_EN_COLA = float(os.getenv("IA_AVISOS_SUNAT_HORAS_EN_COLA") or "1")
AVISOS_CERTIFICADO_DIAS = int(os.getenv("IA_AVISOS_CERTIFICADO_DIAS") or "30")
AVISOS_CERTIFICADO_DIAS_URGENTE = int(os.getenv("IA_AVISOS_CERTIFICADO_DIAS_URGENTE") or "7")
# Asistencia (las faltas y tardanzas las cuenta la API; aquí solo el umbral para que sean un patrón en 30 días).
AVISOS_FALTAS = int(os.getenv("IA_AVISOS_FALTAS") or "3")
AVISOS_TARDANZAS = int(os.getenv("IA_AVISOS_TARDANZAS") or "4")
AVISOS_MINIMO_PROGRAMADOS = int(os.getenv("IA_AVISOS_MINIMO_PROGRAMADOS") or "8")   # días para afirmar una mejora
AVISOS_MINIMO_PUNTUAL = int(os.getenv("IA_AVISOS_MINIMO_PUNTUAL") or "12")          # días para reconocer la puntualidad
# Cambios de precio de un combustible en 30 días para mirar si es irregular (sube y baja, o el doble que antes).
AVISOS_CAMBIOS_DE_PRECIO = int(os.getenv("IA_AVISOS_CAMBIOS_DE_PRECIO") or "4")
TIEMPO_API = float(os.getenv("IA_TIEMPO_API", "10"))        # segundos por llamada a la API
# El pronóstico se entrena en la primera consulta del día de cada tanque (unos 0,5 s por tanque): en el centro, con
# todos los tanques de la empresa, no cabe en una llamada normal. Menos que el corte de la analítica (30 s).
TIEMPO_PRONOSTICO = float(os.getenv("IA_TIEMPO_PRONOSTICO") or "25")
TIEMPO_MODELO = float(os.getenv("IA_TIEMPO_MODELO", "60"))  # la primera carga del modelo tarda ~30 s

# Reglas de merma (docs/v2/backend.md, 4.12). Porcentajes sobre el volumen despachado.
MERMA_TOLERABLE = Decimal(os.getenv("IA_MERMA_TOLERABLE", "0.5"))    # pérdida normal aceptada
DESVIO_OPERATIVO = Decimal(os.getenv("IA_DESVIO_OPERATIVO", "0.2"))  # puntos sobre la merma normal del tanque
REPETICIONES = int(os.getenv("IA_REPETICIONES", "3"))                # veces para considerarlo un patrón
FUGA_MINIMA = Decimal(os.getenv("IA_FUGA_MINIMA", "1"))              # gal o m³ perdidos sin ventas

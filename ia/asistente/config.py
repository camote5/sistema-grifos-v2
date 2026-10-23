"""Configuración del asistente por variables de entorno (.env.example). Sin secretos: usa el token de quien pregunta."""
import os
from decimal import Decimal

API_URL = os.getenv("API_URL", "http://localhost:8081").rstrip("/")
OLLAMA_URL = os.getenv("OLLAMA_URL", "http://127.0.0.1:11434").rstrip("/")
MODELO = os.getenv("IA_MODELO", "qwen3.5:9b")
TIEMPO_API = float(os.getenv("IA_TIEMPO_API", "10"))        # segundos por llamada a la API
TIEMPO_MODELO = float(os.getenv("IA_TIEMPO_MODELO", "60"))  # la primera carga del modelo tarda ~30 s

# Reglas de merma (docs/v2/backend.md, 4.12). Porcentajes sobre el volumen despachado.
MERMA_TOLERABLE = Decimal(os.getenv("IA_MERMA_TOLERABLE", "0.5"))    # pérdida normal aceptada
DESVIO_OPERATIVO = Decimal(os.getenv("IA_DESVIO_OPERATIVO", "0.2"))  # puntos sobre la merma normal del tanque
REPETICIONES = int(os.getenv("IA_REPETICIONES", "3"))                # veces para considerarlo un patrón
FUGA_MINIMA = Decimal(os.getenv("IA_FUGA_MINIMA", "1"))              # gal o m³ perdidos sin ventas

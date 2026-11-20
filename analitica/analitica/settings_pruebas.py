"""
Configuración de las pruebas: valores de mentira para las variables obligatorias. La base y la JWKS
reales las arma el runner (nucleo.pruebas.base_temporal) al empezar.
"""
import os

for nombre, valor in {
    "GRIFO_ANALITICA_SECRET_KEY": "solo-para-pruebas",
    "GRIFO_ANALITICA_ALLOWED_HOSTS": "testserver,localhost",
    "GRIFO_ANALITICA_DB_NAME": "se-define-en-el-runner",
    "GRIFO_ANALITICA_DB_HOST": "localhost",
    "GRIFO_ANALITICA_DB_USER": "se-define-en-el-runner",
    "GRIFO_ANALITICA_DB_PASSWORD": "se-define-en-el-runner",
    "GRIFO_JWKS_URL": "http://127.0.0.1:1/se-define-en-el-runner",
}.items():
    os.environ.setdefault(nombre, valor)
os.environ.setdefault("GRIFO_ANALITICA_DB_PORT", "5433")

from .settings import *  # noqa: E402,F403

TEST_RUNNER = "nucleo.pruebas.base_temporal.RunnerConBaseTemporal"
# Usuario dueño de la base de desarrollo: solo para crear y borrar la base temporal de las pruebas.
GRIFO_ANALITICA_PRUEBAS_ADMIN = os.environ.get("GRIFO_ANALITICA_PRUEBAS_ADMIN",
                                               "postgresql://grifo:grifo@localhost:5433/postgres")

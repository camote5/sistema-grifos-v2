"""
Las pruebas corren contra una base temporal vacía, nunca contra la de desarrollo: el runner crea
grifo_analitica_prueba_<pid>, le aplica datos/migraciones en orden de versión (como Flyway), crea un
usuario con contraseña aleatoria que hereda el rol de solo lectura grifo_analitica y conecta Django con
él. También levanta una JWKS de mentira con una llave RSA propia, para firmar los tokens de prueba. Al
terminar borra la base y el usuario.
"""
import json
import re
import secrets
import threading
from dataclasses import dataclass
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

import jwt
import psycopg
from cryptography.hazmat.primitives.asymmetric import rsa
from django.conf import settings
from django.db import connections
from django.test.runner import DiscoverRunner

MIGRACIONES = Path(settings.BASE_DIR).parent / "datos" / "migraciones"


@dataclass
class Entorno:
    """Lo que las pruebas necesitan del runner: la base como dueño y la llave para firmar tokens."""

    dueno_url: str
    llave_privada: rsa.RSAPrivateKey
    kid: str


ACTUAL: Entorno | None = None


def _version(archivo: Path) -> int:
    return int(re.match(r"V(\d+)__", archivo.name).group(1))


def _url(base: str, nombre: str) -> str:
    return re.sub(r"/[^/]*$", "/" + nombre, base)


class _Jwks(BaseHTTPRequestHandler):
    cuerpo = b""

    def do_GET(self):  # noqa: N802
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.end_headers()
        self.wfile.write(self.cuerpo)

    def log_message(self, *args):
        pass


class RunnerConBaseTemporal(DiscoverRunner):

    def setup_databases(self, **kwargs):
        global ACTUAL
        admin = settings.GRIFO_ANALITICA_PRUEBAS_ADMIN
        self.nombre = f"grifo_analitica_prueba_{secrets.token_hex(4)}"
        self.usuario = f"analitica_prueba_{secrets.token_hex(4)}"
        clave = secrets.token_urlsafe(24)
        with psycopg.connect(admin, autocommit=True) as conexion:
            conexion.execute(f'CREATE DATABASE "{self.nombre}"')
        self.dueno_url = _url(admin, self.nombre)
        with psycopg.connect(self.dueno_url, autocommit=True) as conexion:
            for archivo in sorted(MIGRACIONES.glob("V*.sql"), key=_version):
                conexion.execute(archivo.read_text(encoding="utf-8"))
            conexion.execute(f"CREATE ROLE \"{self.usuario}\" LOGIN PASSWORD '{clave}' IN ROLE grifo_analitica")
        datos = connections["default"].settings_dict
        datos.update(NAME=self.nombre, USER=self.usuario, PASSWORD=clave)
        connections["default"].close()

        llave = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        publica = json.loads(jwt.algorithms.RSAAlgorithm.to_jwk(llave.public_key()))
        kid = secrets.token_hex(8)
        publica.update(kid=kid, use="sig", alg="RS256")
        _Jwks.cuerpo = json.dumps({"keys": [publica]}).encode()
        self.servidor = ThreadingHTTPServer(("127.0.0.1", 0), _Jwks)
        threading.Thread(target=self.servidor.serve_forever, daemon=True).start()
        settings.GRIFO_JWKS_URL = f"http://127.0.0.1:{self.servidor.server_port}/api/v1/auth/jwks"
        ACTUAL = Entorno(self.dueno_url, llave, kid)
        return None

    def teardown_databases(self, old_config, **kwargs):
        connections.close_all()
        self.servidor.shutdown()
        with psycopg.connect(settings.GRIFO_ANALITICA_PRUEBAS_ADMIN, autocommit=True) as conexion:
            conexion.execute(f'DROP DATABASE IF EXISTS "{self.nombre}" WITH (FORCE)')
            conexion.execute(f'DROP ROLE IF EXISTS "{self.usuario}"')

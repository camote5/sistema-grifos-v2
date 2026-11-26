"""
La seguridad de la analítica (docs/v2/backend.md 4.16). Criterios:
1. Solo entra un token RS256 vigente de Spring, de un usuario activo, con rol ADMIN, DUENO o REPORTES y
   sin ingreso pendiente.
2. La analítica solo consulta: los métodos que escriben responden 405 y la base rechaza toda escritura,
   incluso las tablas de public.
3. Sin sus variables de entorno no arranca, y DEBUG viene apagado.
"""
import os
import subprocess
import sys
from pathlib import Path

import jwt
import psycopg
from cryptography.hazmat.primitives.asymmetric import rsa
from django.db import connection
from django.test import SimpleTestCase

from .pruebas import base_temporal
from .pruebas.escenario import Escenario
from .pruebas.tokens import cabecera, token_del_centro

DIARIO = "/analitica/v1/reportes/diario"


class SeguridadTests(SimpleTestCase):
    databases = {"default"}

    @classmethod
    def setUpClass(cls):
        super().setUpClass()
        cls.e = Escenario("s").preparar()

    @classmethod
    def tearDownClass(cls):
        cls.e.cerrar()
        super().tearDownClass()

    def dueno(self, **opciones):
        return cabecera(self.e.dueno, "s.dueno", "DUENO", **opciones)

    def test_la_salud_responde_sin_token(self):
        respuesta = self.client.get("/analitica/salud")
        self.assertEqual(respuesta.status_code, 200)
        self.assertEqual(respuesta.json(), {"estado": "OK"})

    def test_sin_token_responde_401_como_spring(self):
        respuesta = self.client.get(DIARIO)
        self.assertEqual(respuesta.status_code, 401)
        self.assertEqual(respuesta["Content-Type"], "application/problem+json")
        self.assertEqual(respuesta.json()["title"], "No autenticado")

    def test_el_duenio_lee_reportes(self):
        self.assertEqual(self.client.get(DIARIO, **self.dueno()).status_code, 200)

    def test_un_token_de_otra_llave_no_entra(self):
        ajena = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        self.assertEqual(self.client.get(DIARIO, **self.dueno(llave=ajena)).status_code, 401)

    def test_un_token_hs256_no_entra(self):
        hs = jwt.encode({"iss": "grifo-api", "sub": "s.dueno", "iat": 1, "exp": 9999999999, "uid": self.e.dueno,
                         "rol": "DUENO"}, "secreto-solo-para-desarrollo-local-cambiar-en-despliegue", algorithm="HS256",
                        headers={"kid": base_temporal.ACTUAL.kid})
        self.assertEqual(self.client.get(DIARIO, HTTP_AUTHORIZATION="Bearer " + hs).status_code, 401)

    def test_un_token_vencido_no_entra(self):
        self.assertEqual(self.client.get(DIARIO, **self.dueno(vence_en=-120)).status_code, 401)

    def test_otro_emisor_no_entra(self):
        self.assertEqual(self.client.get(DIARIO, **self.dueno(iss="otro")).status_code, 401)

    def test_el_operador_no_lee_reportes(self):
        respuesta = self.client.get(DIARIO, **cabecera(self.e.operador, "s.operador", "OPERADOR"))
        self.assertEqual(respuesta.status_code, 403)
        self.assertEqual(respuesta.json()["detail"], "Tu rol no tiene permiso para esta operación")

    def test_un_ingreso_pendiente_no_lee(self):
        self.assertEqual(self.client.get(DIARIO, **self.dueno(pendiente=True)).status_code, 403)

    def test_una_cuenta_desactivada_no_entra_aunque_su_token_siga_vigente(self):
        inactivo = self.e.usuario("s.inactivo", "ADMIN")
        self.e.conexion.execute("UPDATE usuario SET activo = false WHERE id = %s", (inactivo,))
        respuesta = self.client.get(DIARIO, **cabecera(inactivo, "s.inactivo", "ADMIN"))
        self.assertEqual(respuesta.status_code, 401)
        self.assertEqual(respuesta.json()["detail"], "La cuenta está desactivada")

    def test_los_metodos_que_escriben_responden_405(self):
        for metodo in ("put", "patch", "delete", "post"):
            respuesta = getattr(self.client, metodo)(DIARIO, **self.dueno())
            self.assertEqual(respuesta.status_code, 405, metodo)

    def test_la_conexion_de_django_no_escribe(self):
        with self.assertRaisesMessage(Exception, "read-only transaction"):
            with connection.cursor() as cursor:
                cursor.execute("CREATE TEMP TABLE intrusa (id int)")

    def test_la_conexion_de_django_no_lee_las_tablas(self):
        connection.close()
        with self.assertRaisesMessage(Exception, "permission denied"):
            with connection.cursor() as cursor:
                cursor.execute("SELECT password_hash FROM public.usuario")
        connection.close()

    def test_el_usuario_de_la_analitica_no_escribe_ni_fuera_de_django(self):
        # Sin las opciones de solo lectura de Django: lo impiden los permisos de la base.
        datos = connection.settings_dict
        url = f"postgresql://{datos['USER']}:{datos['PASSWORD']}@{datos['HOST']}:{datos['PORT']}/{datos['NAME']}"
        with psycopg.connect(url, autocommit=True) as directa:
            with self.assertRaisesMessage(Exception, "permission denied"):
                directa.execute("DELETE FROM analitica.venta")


class ConfiguracionTests(SimpleTestCase):

    def arrancar(self, **entorno):
        variables = {k: v for k, v in os.environ.items() if not k.startswith("GRIFO_")}
        variables.update(entorno)
        return subprocess.run([sys.executable, "-c", "import analitica.settings as s; print(s.DEBUG)"],
                              cwd=Path(__file__).resolve().parent.parent, env=variables, capture_output=True,
                              text=True)

    COMPLETO = {"GRIFO_ANALITICA_SECRET_KEY": "x", "GRIFO_ANALITICA_ALLOWED_HOSTS": "a", "GRIFO_ANALITICA_DB_NAME": "a",
                "GRIFO_ANALITICA_DB_HOST": "a", "GRIFO_ANALITICA_DB_USER": "a", "GRIFO_ANALITICA_DB_PASSWORD": "a",
                "GRIFO_JWKS_URL": "http://a"}

    def test_sin_una_variable_obligatoria_no_arranca(self):
        for falta in self.COMPLETO:
            entorno = {k: v for k, v in self.COMPLETO.items() if k != falta}
            resultado = self.arrancar(**entorno)
            self.assertNotEqual(resultado.returncode, 0, falta)
            self.assertIn(f"Falta la variable de entorno {falta}", resultado.stderr)

    def test_debug_viene_apagado(self):
        resultado = self.arrancar(**self.COMPLETO)
        self.assertEqual(resultado.stdout.strip(), "False")


class EnElCentroTests(SimpleTestCase):
    """
    La analítica del centro (docs/v2/backend.md 4.22): la misma aplicación, con GRIFO_JWT_EMISOR=grifo-central.
    Entra el dueño con el token que firma ms-central, y su cuenta se comprueba en la vista analitica.dueno.
    """
    databases = {"default"}

    @classmethod
    def setUpClass(cls):
        super().setUpClass()
        cls.e = Escenario("c").preparar()
        # en el centro esta vista la crea la migración V3 de ms-central; aquí, una equivalente para la prueba
        cls.e.conexion.execute("CREATE TABLE IF NOT EXISTS dueno_de_prueba (id int PRIMARY KEY, username text, activo boolean)")
        cls.e.conexion.execute("DELETE FROM dueno_de_prueba")
        cls.e.conexion.execute("INSERT INTO dueno_de_prueba VALUES (7, 'ana', true), (8, 'baja', false)")
        cls.e.conexion.execute("CREATE OR REPLACE VIEW analitica.dueno AS SELECT id, username, activo FROM dueno_de_prueba")
        cls.e.conexion.execute("GRANT SELECT ON analitica.dueno TO grifo_analitica")

    @classmethod
    def tearDownClass(cls):
        cls.e.conexion.execute("DROP VIEW IF EXISTS analitica.dueno")
        cls.e.conexion.execute("DROP TABLE IF EXISTS dueno_de_prueba")
        cls.e.cerrar()
        super().tearDownClass()

    def del_centro(self, did=7, username="ana", rol="DUENO", **opciones):
        return {"HTTP_AUTHORIZATION": "Bearer " + token_del_centro(did, username, rol, **opciones)}

    def test_el_dueno_entra_con_el_token_del_centro(self):
        with self.settings(GRIFO_JWT_EMISOR="grifo-central"):
            self.assertEqual(self.client.get(DIARIO, **self.del_centro()).status_code, 200)

    def test_en_el_centro_no_entra_el_token_de_una_sede(self):
        with self.settings(GRIFO_JWT_EMISOR="grifo-central"):
            self.assertEqual(self.client.get(DIARIO, **cabecera(self.e.dueno, "c.dueno", "DUENO")).status_code, 401)

    def test_en_una_sede_no_entra_el_token_del_centro(self):
        self.assertEqual(self.client.get(DIARIO, **self.del_centro()).status_code, 401)

    def test_del_centro_solo_entra_el_rol_dueno(self):
        with self.settings(GRIFO_JWT_EMISOR="grifo-central"):
            self.assertEqual(self.client.get(DIARIO, **self.del_centro(rol="ADMIN")).status_code, 403)

    def test_un_dueno_desactivado_o_que_no_existe_no_entra(self):
        with self.settings(GRIFO_JWT_EMISOR="grifo-central"):
            self.assertEqual(self.client.get(DIARIO, **self.del_centro(did=8, username="baja")).status_code, 401)
            self.assertEqual(self.client.get(DIARIO, **self.del_centro(did=99, username="nadie")).status_code, 401)

    def test_las_estaciones_se_listan_para_elegir_de_cual_pedir_el_reporte(self):
        respuesta = self.client.get("/analitica/v1/estaciones", **cabecera(self.e.dueno, "c.dueno", "DUENO"))
        self.assertEqual(respuesta.status_code, 200)
        codigos = [e["codigo"] for e in respuesta.json()]
        self.assertIn(self.e.estacion_codigo, codigos)
        self.assertEqual(sorted(respuesta.json()[0]), ["activo", "codigo", "id", "nombre"])

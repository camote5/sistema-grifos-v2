"""Pruebas del proyecto base (GRIFO-14). Necesitan la base de datos de datos/."""
from django.test import TestCase

from acceso.simulacion import con_sesion

from .models import Rol, Turno


class ModeloCompartidoTests(TestCase):
    """El panel lee el modelo de GRIFO-12; no lo crea."""

    databases = {"default"}

    def test_los_roles_del_negocio_existen(self):
        codigos = set(Rol.objects.values_list("codigo", flat=True))
        # Roles de la v2 (migración V2): OPERADOR reemplaza a CAJERO y PLAYERO.
        self.assertEqual(codigos, {"ADMIN", "OPERADOR", "DUENO", "REPORTES"})

    def test_los_turnos_del_negocio_existen(self):
        self.assertEqual(Turno.objects.count(), 3)

    def test_los_modelos_no_son_gestionados_por_django(self):
        self.assertFalse(Rol._meta.managed)
        self.assertFalse(Turno._meta.managed)


class SaludTests(TestCase):
    def test_salud_responde_ok_con_las_tablas_del_modelo(self):
        respuesta = self.client.get("/salud/")
        self.assertEqual(respuesta.status_code, 200)
        cuerpo = respuesta.json()
        self.assertEqual(cuerpo["estado"], "OK")
        # 28 de la V1, más empresa, estacion, terminal y sesion_terminal (V2), serie_comprobante (V3)
        # y analisis_ia (V4).
        self.assertEqual(cuerpo["tablas"], 34)

    def test_inicio_muestra_los_roles(self):
        con_sesion(self.client)  # el inicio pide sesión desde GRIFO-20
        respuesta = self.client.get("/")
        self.assertEqual(respuesta.status_code, 200)
        self.assertContains(respuesta, "Administrador")

"""
Runner de pruebas del panel.

El panel no tiene base de datos (DATABASES = {}): todo lo pide a la API, que en las pruebas se
simula con acceso/simulacion.py. Este runner evita que Django intente crear una base de pruebas.
"""
from django.test.runner import DiscoverRunner


class SinBaseRunner(DiscoverRunner):
    def setup_databases(self, **kwargs):
        return []

    def teardown_databases(self, old_config, **kwargs):
        return None

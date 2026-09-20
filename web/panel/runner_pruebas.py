"""
Runner de pruebas del panel.

Django normalmente crea una base de pruebas vacía y aplica sus migraciones.
Aquí no sirve: el modelo del negocio lo crean las migraciones de
datos/migraciones (GRIFO-12) y los modelos son managed = False, así que una
base recién creada por Django no tendría ninguna tabla del negocio.

Este runner usa la base ya configurada (la de datos/docker-compose.yml en local,
la del servicio de Postgres en CI). Las pruebas del panel son de solo lectura.
"""
from django.test.runner import DiscoverRunner


class BaseCompartidaRunner(DiscoverRunner):
    def setup_databases(self, **kwargs):
        return []

    def teardown_databases(self, old_config, **kwargs):
        return None

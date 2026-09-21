"""
Modelos del panel.

Las tablas del negocio las crea y las versiona datos/migraciones (GRIFO-12),
que es la fuente única del modelo. Aquí se declaran con managed = False:
Django las lee, pero no las crea ni las modifica.

Por ahora solo se mapean las tablas que el panel necesita para comprobar la
conexión. El resto se irá agregando en las historias de cada módulo.
"""
from django.db import models


class Rol(models.Model):
    codigo = models.CharField(max_length=20, unique=True)
    nombre = models.CharField(max_length=50)

    class Meta:
        managed = False
        db_table = "rol"
        verbose_name_plural = "roles"

    def __str__(self):
        return self.nombre


class Turno(models.Model):
    nombre = models.CharField(max_length=30, unique=True)
    hora_inicio = models.TimeField()
    hora_fin = models.TimeField()

    class Meta:
        managed = False
        db_table = "turno"

    def __str__(self):
        return f"{self.nombre} ({self.hora_inicio:%H:%M}-{self.hora_fin:%H:%M})"

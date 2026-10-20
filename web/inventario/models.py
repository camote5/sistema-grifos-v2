"""
Catálogos de inventario que el panel lee directamente de la base (managed = False).

Solo se leen para llenar listas desplegables, por ejemplo el tanque de una manguera
(GRIFO-34). Crear o editar va siempre por la API.
"""
from django.db import models


class Producto(models.Model):
    codigo = models.CharField(max_length=20, unique=True)
    nombre = models.CharField(max_length=100)
    tipo = models.CharField(max_length=12)
    activo = models.BooleanField()

    class Meta:
        managed = False
        db_table = "producto"

    def __str__(self):
        return self.nombre


class Tanque(models.Model):
    codigo = models.CharField(max_length=20, unique=True)
    producto = models.ForeignKey(Producto, on_delete=models.DO_NOTHING, db_column="producto_id")
    activo = models.BooleanField()

    class Meta:
        managed = False
        db_table = "tanque"

    def __str__(self):
        return f"{self.codigo} · {self.producto.nombre}"


def tanques_para_elegir() -> list[tuple[int, str]]:
    """Tanques activos como opciones de un formulario: [(id, "TQ-01 · Gasohol 90"), ...]."""
    return [(t.id, str(t)) for t in Tanque.objects.filter(activo=True).select_related("producto").order_by("codigo")]

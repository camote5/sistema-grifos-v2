from django.urls import path

from . import views

app_name = "inventario"

urlpatterns = [
    path("islas/", views.lista_islas, name="lista_islas"),
    path("islas/nueva/", views.crear_isla, name="crear_isla"),
    path("islas/<int:isla_id>/estado/", views.cambiar_estado_isla, name="cambiar_estado_isla"),
    path("islas/<int:isla_id>/surtidores/", views.agregar_surtidor, name="agregar_surtidor"),
    path("islas/<int:isla_id>/surtidores/<int:surtidor_id>/estado/", views.cambiar_estado_surtidor,
         name="cambiar_estado_surtidor"),
    path("islas/<int:isla_id>/surtidores/<int:surtidor_id>/mangueras/", views.agregar_manguera,
         name="agregar_manguera"),
    path("islas/<int:isla_id>/surtidores/<int:surtidor_id>/mangueras/<int:manguera_id>/estado/",
         views.cambiar_estado_manguera, name="cambiar_estado_manguera"),
]

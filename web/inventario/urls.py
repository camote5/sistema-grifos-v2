from django.urls import path

from . import views

app_name = "inventario"

urlpatterns = [
    path("productos/", views.lista_productos, name="lista_productos"),
    path("productos/nuevo/", views.nuevo_producto, name="nuevo_producto"),
    path("productos/<int:producto_id>/", views.detalle_producto, name="detalle_producto"),
    path("productos/<int:producto_id>/editar/", views.editar_producto, name="editar_producto"),
    path("productos/<int:producto_id>/precio/", views.cambiar_precio, name="cambiar_precio"),
    path("tanques/", views.lista_tanques, name="lista_tanques"),
    path("tanques/nuevo/", views.nuevo_tanque, name="nuevo_tanque"),
    path("tanques/<int:tanque_id>/", views.editar_tanque, name="editar_tanque"),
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

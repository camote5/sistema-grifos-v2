from django.urls import path

from . import views

app_name = "configuracion"

urlpatterns = [
    path("estacion-elegida/", views.elegir_estacion, name="elegir_estacion"),
    path("estaciones/", views.estaciones, name="estaciones"),
    path("estaciones/nueva/", views.estacion, name="nueva_estacion"),
    path("estaciones/<int:id_>/", views.estacion, name="estacion"),
    path("estaciones/<int:id_>/bloqueo/", views.bloqueo, name="bloqueo"),
    path("empresa/", views.empresa, name="empresa"),
    path("terminales/", views.terminales, name="terminales"),
    path("solicitudes/", views.solicitudes, name="solicitudes"),
    path("historial/", views.historial, name="historial"),
    path("clientes/", views.clientes, name="clientes"),
    path("clientes/nuevo/", views.cliente, name="nuevo_cliente"),
    path("clientes/<int:id_>/", views.cliente, name="cliente"),
]

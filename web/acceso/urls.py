from django.urls import path

from . import views

app_name = "acceso"

urlpatterns = [
    path("", views.iniciar_sesion, name="iniciar_sesion"),
    path("salir/", views.cerrar_sesion, name="cerrar_sesion"),
]

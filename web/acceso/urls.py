from django.urls import path

from . import views

app_name = "acceso"

urlpatterns = [
    path("", views.iniciar_sesion, name="iniciar_sesion"),
    path("salir/", views.cerrar_sesion, name="cerrar_sesion"),
    path("terminal/", views.activar_terminal, name="activar_terminal"),
    path("clave/", views.cambiar_clave, name="cambiar_clave"),
    path("espera/", views.espera, name="espera"),
    path("espera/continuar/", views.continuar, name="continuar"),
    path("avisos/ticket/", views.ticket_avisos, name="ticket_avisos"),
]

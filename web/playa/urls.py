from django.urls import path

from . import views

app_name = "playa"

urlpatterns = [
    path("", views.terminal, name="terminal"),
    path("estado.json", views.estado, name="estado"),
    path("vender", views.vender, name="vender"),
    path("documento/<str:numero>.json", views.documento, name="documento"),
    path("caja/abrir", views.abrir_caja, name="abrir_caja"),
    path("arqueo/", views.arqueo, name="arqueo"),
    path("cerrar-turno", views.cerrar_turno, name="cerrar_turno"),
    path("ticket/<int:venta_id>/", views.ticket, name="ticket"),
]

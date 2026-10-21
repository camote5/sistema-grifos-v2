from django.urls import include, path

from tablero import views

urlpatterns = [
    path("", views.inicio, name="inicio"),
    path("salud/", views.salud, name="salud"),
    path("acceso/", include("acceso.urls")),
    path("playa/", include("playa.urls")),
    path("panel/", include("tablero.urls")),
    path("inventario/", include("inventario.urls")),
    path("personal/", include("personal.urls")),
    path("configuracion/", include("configuracion.urls")),
]

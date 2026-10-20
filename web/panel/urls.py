from django.contrib import admin
from django.urls import include, path

from tablero import views

urlpatterns = [
    path("", views.inicio, name="inicio"),
    path("salud/", views.salud, name="salud"),
    path("acceso/", include("acceso.urls")),
    path("inventario/", include("inventario.urls")),
    path("admin/", admin.site.urls),
]

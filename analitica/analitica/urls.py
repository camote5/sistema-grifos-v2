from django.urls import include, path

from nucleo.vistas import salud

urlpatterns = [
    path("analitica/salud", salud),
    path("analitica/v1/reportes/", include("reportes.urls")),
]

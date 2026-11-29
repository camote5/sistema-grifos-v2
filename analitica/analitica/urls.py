from django.urls import include, path

from nucleo.vistas import salud
from reportes.views import estaciones

urlpatterns = [
    path("analitica/salud", salud),
    path("analitica/v1/reportes/", include("reportes.urls")),
    path("analitica/v1/estaciones", estaciones),
    path("analitica/v1/pronostico/", include("pronostico.urls")),
    path("analitica/v1/hallazgos", include("hallazgos.urls")),
]

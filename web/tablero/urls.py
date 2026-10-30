from django.urls import path

from . import views

app_name = "tablero"

urlpatterns = [
    path("", views.resumen, name="resumen"),
    path("en-vivo/", views.en_vivo, name="en_vivo"),
    path("precios/<int:producto_id>/", views.cambiar_precio, name="cambiar_precio"),
    path("cajas/", views.cajas, name="cajas"),
    path("cajas/<int:caja_id>/", views.caja, name="caja"),
    path("comprobantes/", views.comprobantes, name="comprobantes"),
    path("comprobantes/<int:comprobante_id>/reintentar/", views.reintentar, name="reintentar"),
    path("comprobantes/<int:comprobante_id>/anular/", views.anular, name="anular"),
    path("reportes/", views.reportes, name="reportes"),
    path("asistente/", views.asistente, name="asistente"),
]

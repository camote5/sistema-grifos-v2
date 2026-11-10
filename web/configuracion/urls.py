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
    path("terminales/<int:terminal_id>/", views.terminal, name="terminal"),
    path("solicitudes/", views.solicitudes, name="solicitudes"),
    path("historial/", views.historial, name="historial"),
    path("clientes/", views.clientes, name="clientes"),
    path("clientes/nuevo/", views.cliente, name="nuevo_cliente"),
    path("clientes/<int:id_>/", views.cliente, name="cliente"),
    path("clientes/<int:id_>/credito/", views.credito, name="credito"),
    path("clientes/<int:id_>/credito/linea/", views.credito_linea, name="credito_linea"),
    path("clientes/<int:id_>/credito/pagos/", views.credito_pago, name="credito_pago"),
    path("clientes/<int:id_>/credito/pagos/<int:pago_id>/anular/", views.credito_anular_pago,
         name="credito_anular_pago"),
    path("clientes/<int:id_>/credito/<str:de>/<int:registro_id>/documentos/", views.credito_adjunto,
         name="credito_adjunto"),
    path("clientes/<int:id_>/credito/devoluciones/<int:devolucion_id>/registrar/", views.credito_devolucion,
         name="credito_devolucion"),
    path("clientes/<int:id_>/credito/unidades/", views.credito_unidad, name="credito_unidad_nueva"),
    path("clientes/<int:id_>/credito/unidades/<int:unidad_id>/", views.credito_unidad, name="credito_unidad"),
    path("clientes/<int:id_>/credito/documentos/<int:documento_id>/", views.credito_documento,
         name="credito_documento"),
    path("clientes/<int:id_>/credito/descarga/", views.credito_descarga, name="credito_descarga"),
]

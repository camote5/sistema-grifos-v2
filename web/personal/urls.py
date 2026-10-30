from django.urls import path

from . import views

app_name = "personal"

urlpatterns = [
    path("", views.lista, name="lista"),
    path("trabajadores/nuevo/", views.trabajador, name="nuevo_trabajador"),
    path("trabajadores/<int:id_>/", views.trabajador, name="trabajador"),
    path("cuentas/nueva/", views.usuario, name="nuevo_usuario"),
    path("cuentas/<int:id_>/", views.usuario, name="usuario"),
    path("cuentas/<int:id_>/clave/", views.restablecer_clave, name="restablecer_clave"),
    path("cuentas/<int:id_>/pin/", views.asignar_pin, name="asignar_pin"),
    path("trabajadores/<int:id_>/ficha/", views.ficha, name="ficha"),
    path("jornadas/<int:id_>/corregir/", views.corregir_jornada, name="corregir_jornada"),
    path("programacion/", views.programacion, name="programacion"),
    path("programacion/copiar/", views.copiar_semana, name="copiar_semana"),
    path("anomalias/", views.anomalias, name="anomalias"),
    path("resumen.csv", views.resumen_csv, name="resumen_csv"),
]

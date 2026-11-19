from django.urls import path

from . import views

urlpatterns = [
    path("diario", views.diario),
    path("semanal", views.semanal),
    path("mensual", views.mensual),
]

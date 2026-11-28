from django.urls import path

from . import views

urlpatterns = [path("consumo", views.de_consumo), path("tanques", views.de_tanques)]

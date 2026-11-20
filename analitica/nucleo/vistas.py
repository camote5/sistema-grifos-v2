from django.db import connection
from rest_framework.decorators import api_view, authentication_classes, permission_classes
from rest_framework.response import Response


@api_view(["GET"])
@authentication_classes([])
@permission_classes([])
def salud(request):
    """Público: el servicio responde y alcanza a la base. No dice nada más."""
    try:
        with connection.cursor() as cursor:
            cursor.execute("SELECT 1")
    except Exception:
        return Response({"estado": "SIN_BASE"}, status=503)
    return Response({"estado": "OK"})

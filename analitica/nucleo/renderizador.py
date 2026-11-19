"""JSON con los decimales tal cual salen de la base (16.50 sigue siendo 16.50): nunca pasan por float."""
import simplejson
from rest_framework.renderers import JSONRenderer


class JsonExacto(JSONRenderer):

    def render(self, data, accepted_media_type=None, renderer_context=None):
        if data is None:
            return b""
        return simplejson.dumps(data, use_decimal=True, ensure_ascii=False, separators=(",", ":")).encode("utf-8")

"""Formularios del inventario. Validan el formato; las reglas del negocio las valida la API."""
from decimal import Decimal

from django import forms
from django.core.validators import RegexValidator

codigo_valido = RegexValidator(r"^[A-Za-z0-9-]+$", "Solo letras, números y guion.")


class IslaForm(forms.Form):
    codigo = forms.CharField(label="Código", max_length=10, validators=[codigo_valido],
                             widget=forms.TextInput(attrs={"placeholder": "I-01"}))
    nombre = forms.CharField(label="Nombre", max_length=50, widget=forms.TextInput(attrs={"placeholder": "Isla 1"}))


class SurtidorForm(forms.Form):
    """Se repite una vez por isla en la misma página: sin id automático para no duplicarlos."""

    def __init__(self, *args, **kwargs):
        kwargs.setdefault("auto_id", False)
        super().__init__(*args, **kwargs)

    codigo = forms.CharField(label="Código del surtidor", max_length=10, validators=[codigo_valido],
                             widget=forms.TextInput(attrs={"placeholder": "S-01"}))


class MangueraForm(forms.Form):
    numero = forms.IntegerField(label="Número", min_value=1, max_value=8)
    tanque = forms.TypedChoiceField(label="Tanque", coerce=int)

    def __init__(self, *args, tanques: list[tuple[int, str]], **kwargs):
        kwargs.setdefault("auto_id", False)  # se repite una vez por surtidor
        super().__init__(*args, **kwargs)
        self.fields["tanque"].choices = [("", "Elige un tanque")] + tanques


# ---------- Productos y tanques (GRIFO-28) ----------

TIPOS = [("COMBUSTIBLE", "Combustible"), ("TIENDA", "Tienda")]
UNIDADES = [("GAL", "Galón"), ("M3", "Metro cúbico (m³, GNV)"), ("UND", "Unidad")]


class ProductoForm(forms.Form):
    codigo = forms.CharField(label="Código", max_length=20, validators=[codigo_valido])
    nombre = forms.CharField(label="Nombre", max_length=80)
    tipo = forms.ChoiceField(label="Tipo", choices=TIPOS)
    unidad = forms.ChoiceField(label="Unidad", choices=UNIDADES)
    precio = forms.DecimalField(label="Precio inicial (S/)", required=False, min_value=Decimal("0.01"),
                                max_digits=10, decimal_places=2, help_text="Opcional; se puede fijar después.")


class ProductoEdicionForm(forms.Form):
    nombre = forms.CharField(label="Nombre", max_length=80)
    activo = forms.BooleanField(label="Activo", required=False)


class ProductoCorreccionForm(ProductoEdicionForm):
    """En la primera hora y sin movimientos también se corrigen código y unidad (docs/v2/backend.md, 4.11)."""
    codigo = forms.CharField(label="Código", max_length=20, validators=[codigo_valido])
    unidad = forms.ChoiceField(label="Unidad", choices=UNIDADES)
    field_order = ["codigo", "nombre", "unidad", "activo"]


class PrecioForm(forms.Form):
    precio = forms.DecimalField(label="Nuevo precio (S/)", min_value=Decimal("0.01"), max_digits=10,
                                decimal_places=2)


def _galones(etiqueta: str, minimo: str) -> forms.DecimalField:
    return forms.DecimalField(label=etiqueta, min_value=Decimal(minimo), max_digits=12, decimal_places=3)


class TanqueForm(forms.Form):
    codigo = forms.CharField(label="Código", max_length=20, validators=[codigo_valido])
    producto = forms.TypedChoiceField(label="Combustible", coerce=int)
    capacidad = _galones("Capacidad (gal)", "0.001")
    nivel_minimo = _galones("Nivel mínimo (gal)", "0")
    nivel_critico = _galones("Nivel crítico (gal)", "0")

    def __init__(self, *args, combustibles: list[tuple[int, str]], **kwargs):
        super().__init__(*args, **kwargs)
        self.fields["producto"].choices = [("", "Elige un combustible")] + combustibles


class TanqueEdicionForm(forms.Form):
    nivel_minimo = _galones("Nivel mínimo (gal)", "0")
    nivel_critico = _galones("Nivel crítico (gal)", "0")
    activo = forms.BooleanField(label="Activo", required=False)


class TanqueCorreccionForm(TanqueEdicionForm):
    """En la primera hora y sin movimientos también se corrigen código, combustible y capacidad (4.11)."""
    codigo = forms.CharField(label="Código", max_length=20, validators=[codigo_valido])
    producto = forms.TypedChoiceField(label="Combustible", coerce=int)
    capacidad = _galones("Capacidad (gal)", "0.001")
    field_order = ["codigo", "producto", "capacidad", "nivel_minimo", "nivel_critico", "activo"]

    def __init__(self, *args, combustibles: list[tuple[int, str]], **kwargs):
        super().__init__(*args, **kwargs)
        self.fields["producto"].choices = combustibles

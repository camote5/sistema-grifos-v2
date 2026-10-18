"""Formularios del inventario. Validan el formato; las reglas del negocio las valida la API."""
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

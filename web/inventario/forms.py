"""Formularios del inventario. Validan el formato; las reglas del negocio las valida la API."""
from decimal import Decimal

from django import forms
from django.core.validators import RegexValidator

codigo_valido = RegexValidator(r"^[A-Za-z0-9-]+$", "Solo letras, números y guion.")


class IslaForm(forms.Form):
    codigo = forms.CharField(label="Código", max_length=10, validators=[codigo_valido],
                             widget=forms.TextInput(attrs={"placeholder": "I-01"}))
    nombre = forms.CharField(label="Nombre", max_length=50, widget=forms.TextInput(attrs={"placeholder": "Isla 1"}))


class MangueraForm(forms.Form):
    """Agregar o reasignar una manguera: el número lo pone la API; aquí solo se elige un ramal libre (4.13)."""
    ramal = forms.TypedChoiceField(label="Ramal libre", coerce=int)

    def __init__(self, *args, ramales: list[tuple[int, str]], **kwargs):
        kwargs.setdefault("auto_id", False)  # se repite una vez por surtidor y por manguera
        super().__init__(*args, **kwargs)
        self.fields["ramal"].choices = [("", "Elige un ramal")] + ramales


# ---------- Productos y tanques (GRIFO-28) ----------

TIPOS = [("COMBUSTIBLE", "Combustible"), ("TIENDA", "Tienda")]
# Combustibles: galón (gasoholes, diésel, GLP), litro y metro cúbico (GNV). La tienda vende por unidad.
UNIDADES_COMBUSTIBLE = [("GAL", "Galón (gal)"), ("L", "Litro (L)"), ("M3", "Metro cúbico (m³)")]
UNIDADES = UNIDADES_COMBUSTIBLE + [("UND", "Unidad (und)")]
SIMBOLOS = {"GAL": "gal", "L": "L", "M3": "m³", "UND": "und"}


class ProductoForm(forms.Form):
    codigo = forms.CharField(label="Código", max_length=20, validators=[codigo_valido])
    nombre = forms.CharField(label="Nombre", max_length=80)
    tipo = forms.ChoiceField(label="Tipo", choices=TIPOS)
    unidad = forms.ChoiceField(label="Unidad", choices=UNIDADES)
    precio = forms.DecimalField(label="Precio inicial (S/)", required=False, min_value=Decimal("0.01"),
                                max_digits=10, decimal_places=2, help_text="Opcional; se puede fijar después.")
    letra_ramal = forms.CharField(label="Letra de ramal", max_length=1, required=False,
                                  help_text="Solo combustibles: P para Premium da los ramales P-R-1, P-R-2…")

    def clean_letra_ramal(self) -> str | None:
        letra = self.cleaned_data["letra_ramal"].strip().upper()
        if letra and not ("A" <= letra <= "Z"):
            raise forms.ValidationError("Una sola letra, de la A a la Z.")
        return letra or None

    def clean(self):
        datos = super().clean()
        if datos.get("tipo") == "COMBUSTIBLE" and not datos.get("letra_ramal"):
            self.add_error("letra_ramal", "Un combustible necesita su letra de ramal.")
        return datos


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


def con_unidad(formulario: forms.Form, unidad: str) -> None:
    """Capacidad y niveles se miden en la unidad del combustible del tanque: la etiqueta la muestra."""
    simbolo = SIMBOLOS.get(unidad, "gal")
    for campo, etiqueta in (("capacidad", "Capacidad"), ("nivel_minimo", "Nivel mínimo"),
                            ("nivel_critico", "Nivel crítico")):
        if campo in formulario.fields:
            formulario.fields[campo].label = f"{etiqueta} ({simbolo})"


class _ConUnidadDelCombustible:
    """
    El tanque mide en la unidad de su combustible: se elige la unidad y solo valen los combustibles
    que se venden en ella. combustibles: (id, etiqueta, unidad).
    """

    def _preparar(self, combustibles: list[tuple[int, str, str]], vacio: bool) -> None:
        self.unidades = {id_: unidad for id_, _, unidad in combustibles}
        opciones = [(id_, etiqueta) for id_, etiqueta, _ in combustibles]
        self.fields["producto"].choices = ([("", "Elige un combustible")] if vacio else []) + opciones
        con_unidad(self, self.data.get("unidad") or self.initial.get("unidad") or "GAL")

    def clean(self):
        datos = super().clean()
        datos["unidad"] = datos.get("unidad") or "GAL"  # sin elegir, galón, como antes de las unidades
        producto, unidad = datos.get("producto"), datos["unidad"]
        if producto and self.unidades.get(producto) != unidad:
            self.add_error("producto", f"Ese combustible no se vende en {SIMBOLOS[unidad]}.")
        return datos


class TanqueForm(_ConUnidadDelCombustible, forms.Form):
    codigo = forms.CharField(label="Código", max_length=20, validators=[codigo_valido])
    unidad = forms.ChoiceField(label="Unidad de medida", choices=UNIDADES_COMBUSTIBLE, initial="GAL", required=False)
    producto = forms.TypedChoiceField(label="Combustible", coerce=int)
    capacidad = _galones("Capacidad (gal)", "0.001")
    nivel_minimo = _galones("Nivel mínimo (gal)", "0")
    nivel_critico = _galones("Nivel crítico (gal)", "0")
    ramales = forms.IntegerField(label="Ramales (salidas del tanque)", min_value=1, max_value=12, initial=1)

    def __init__(self, *args, combustibles: list[tuple[int, str, str]], **kwargs):
        super().__init__(*args, **kwargs)
        self._preparar(combustibles, vacio=True)


class TanqueEdicionForm(forms.Form):
    nivel_minimo = _galones("Nivel mínimo (gal)", "0")
    nivel_critico = _galones("Nivel crítico (gal)", "0")
    activo = forms.BooleanField(label="Activo", required=False)
    # Solo sube: para quitar uno se retira un ramal libre desde la lista (4.13).
    ramales = forms.IntegerField(label="Ramales activos", min_value=1, max_value=12, required=False)


class TanqueCorreccionForm(_ConUnidadDelCombustible, TanqueEdicionForm):
    """En la primera hora y sin movimientos también se corrigen código, combustible y capacidad (4.11)."""
    codigo = forms.CharField(label="Código", max_length=20, validators=[codigo_valido])
    unidad = forms.ChoiceField(label="Unidad de medida", choices=UNIDADES_COMBUSTIBLE, required=False)
    producto = forms.TypedChoiceField(label="Combustible", coerce=int)
    capacidad = _galones("Capacidad (gal)", "0.001")
    field_order = ["codigo", "unidad", "producto", "capacidad", "nivel_minimo", "nivel_critico", "activo", "ramales"]

    def __init__(self, *args, combustibles: list[tuple[int, str, str]], **kwargs):
        super().__init__(*args, **kwargs)
        self._preparar(combustibles, vacio=False)

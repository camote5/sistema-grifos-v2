from django import forms


class EstacionForm(forms.Form):
    codigo = forms.RegexField(label="Código", regex=r"^[A-Za-z0-9-]{1,10}$",
                              error_messages={"invalid": "Letras, números y guion; hasta 10."})
    nombre = forms.CharField(label="Nombre", max_length=80)
    direccion = forms.CharField(label="Dirección", max_length=200)
    codigoSunat = forms.RegexField(label="Código de establecimiento SUNAT", regex=r"^\d{4}$",
                                   help_text="El código de anexo; 0000 es el domicilio fiscal.",
                                   error_messages={"invalid": "Tiene 4 dígitos."})
    activo = forms.BooleanField(label="Activa", required=False, initial=True)

    def __init__(self, *args, edicion: bool = False, **kwargs):
        super().__init__(*args, **kwargs)
        if edicion:
            del self.fields["codigo"]
            del self.fields["codigoSunat"]
        else:
            del self.fields["activo"]


class TerminalForm(forms.Form):
    codigo = forms.RegexField(label="Código", regex=r"^[A-Za-z0-9-]{1,10}$",
                              error_messages={"invalid": "Letras, números y guion; hasta 10."})
    nombre = forms.CharField(label="Nombre", max_length=50, help_text="Por ejemplo: Playa isla 1, caja de oficina.")
    islaId = forms.TypedChoiceField(label="Isla", coerce=int, required=False, empty_value=None,
                                    help_text="Vacío para una terminal de oficina.")

    def __init__(self, *args, islas=(), **kwargs):
        super().__init__(*args, **kwargs)
        self.fields["islaId"].choices = [("", "— Oficina (sin isla) —")] + list(islas)


class ClienteForm(forms.Form):
    ruc = forms.RegexField(label="RUC", regex=r"^\d{11}$", error_messages={"invalid": "El RUC tiene 11 dígitos."})
    razonSocial = forms.CharField(label="Razón social", max_length=150)
    direccion = forms.CharField(label="Dirección", max_length=200, required=False)
    telefono = forms.CharField(label="Teléfono", max_length=15, required=False)
    email = forms.EmailField(label="Correo", required=False)
    limiteCredito = forms.DecimalField(label="Límite de crédito (S/)", min_value=0, max_digits=12, decimal_places=2)
    activo = forms.BooleanField(label="Activo", required=False, initial=True)

    def __init__(self, *args, edicion: bool = False, **kwargs):
        super().__init__(*args, **kwargs)
        if edicion:
            del self.fields["ruc"]
        else:
            # Al registrarlo, la API toma la razón social y la dirección fiscal de SUNAT.
            del self.fields["activo"], self.fields["razonSocial"], self.fields["direccion"]
            self.fields["ruc"].help_text = ("La razón social y la dirección fiscal se toman de SUNAT. "
                                            "El RUC debe existir y estar ACTIVO.")


class EmpresaForm(forms.Form):
    ruc = forms.RegexField(label="RUC", regex=r"^\d{11}$", error_messages={"invalid": "El RUC tiene 11 dígitos."})
    razonSocial = forms.CharField(label="Razón social", max_length=150)
    nombreComercial = forms.CharField(label="Nombre comercial", max_length=100, required=False)
    direccionFiscal = forms.CharField(label="Dirección fiscal", max_length=200)
    ubigeo = forms.RegexField(label="Ubigeo", regex=r"^\d{6}$", required=False,
                              error_messages={"invalid": "Tiene 6 dígitos."})

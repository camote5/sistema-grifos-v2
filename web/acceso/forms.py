from django import forms


class InicioSesionForm(forms.Form):
    username = forms.CharField(label="Usuario", max_length=40,
                               widget=forms.TextInput(attrs={"autofocus": True, "autocomplete": "username"}))
    password = forms.CharField(label="Contraseña", max_length=72,
                               widget=forms.PasswordInput(attrs={"autocomplete": "current-password"}))


class IngresoPinForm(forms.Form):
    """El operador toca su nombre en la terminal y escribe su PIN (docs/v2/backend.md, 4.2)."""
    usuario = forms.IntegerField(min_value=1)
    pin = forms.RegexField(regex=r"^\d{4,6}$", max_length=6)


class RegistroDeTerminalForm(forms.Form):
    referencia = forms.CharField(label="Referencia del equipo", max_length=50,
                                 widget=forms.TextInput(attrs={"autofocus": True, "autocomplete": "off"}))


class CodigoDeActivacionForm(forms.Form):
    codigo = forms.CharField(label="Código", max_length=9,
                             widget=forms.TextInput(attrs={"placeholder": "XXXX-XXXX", "autocomplete": "off",
                                                           "autofocus": True, "autocapitalize": "characters"}))


class CambiarClaveForm(forms.Form):
    actual = forms.CharField(label="Contraseña actual", widget=forms.PasswordInput)
    nueva = forms.CharField(label="Contraseña nueva", min_length=8, max_length=72, widget=forms.PasswordInput)
    repetir = forms.CharField(label="Repite la contraseña nueva", widget=forms.PasswordInput)

    def clean(self):
        datos = super().clean()
        if datos.get("nueva") and datos.get("nueva") != datos.get("repetir"):
            self.add_error("repetir", "Las contraseñas no coinciden.")
        return datos

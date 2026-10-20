from django import forms


class InicioSesionForm(forms.Form):
    username = forms.CharField(label="Usuario", max_length=40,
                               widget=forms.TextInput(attrs={"autofocus": True, "autocomplete": "username"}))
    password = forms.CharField(label="Contraseña", max_length=72,
                               widget=forms.PasswordInput(attrs={"autocomplete": "current-password"}))

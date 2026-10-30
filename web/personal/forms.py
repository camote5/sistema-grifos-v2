from django import forms

# Los turnos de V1 (fijos): el panel solo los muestra.
TURNOS = [(1, "Mañana 06–14"), (2, "Tarde 14–22"), (3, "Noche 22–06")]

ROLES = [("OPERADOR", "Operador de playa"), ("ADMIN", "Administrador"), ("DUENO", "Dueño"),
         ("REPORTES", "Servicio de reportes (IA)")]


class TrabajadorForm(forms.Form):
    dni = forms.RegexField(label="DNI", regex=r"^\d{8}$", error_messages={"invalid": "El DNI tiene 8 dígitos."})
    nombres = forms.CharField(label="Nombres", max_length=80)
    apellidos = forms.CharField(label="Apellidos", max_length=80)
    telefono = forms.RegexField(label="Teléfono", regex=r"^\+?\d{6,15}$", required=False,
                                error_messages={"invalid": "Solo números, de 6 a 15 dígitos."})
    fechaIngreso = forms.DateField(label="Fecha de ingreso", required=False,
                                   widget=forms.DateInput(attrs={"type": "date"}))
    activo = forms.BooleanField(label="Activo", required=False, initial=True)

    def __init__(self, *args, edicion: bool = False, **kwargs):
        super().__init__(*args, **kwargs)
        if edicion:
            del self.fields["dni"]
            del self.fields["fechaIngreso"]
        else:
            del self.fields["activo"]


class UsuarioForm(forms.Form):
    username = forms.RegexField(label="Usuario", regex=r"^[A-Za-z0-9._-]{3,40}$",
                                error_messages={"invalid": "Usa letras, números, punto o guion (3 a 40)."})
    email = forms.EmailField(label="Correo", required=False)
    password = forms.CharField(label="Contraseña inicial", min_length=8, max_length=72, widget=forms.PasswordInput)
    rol = forms.ChoiceField(label="Rol", choices=ROLES)
    trabajadorId = forms.TypedChoiceField(label="Trabajador", coerce=int, required=False, empty_value=None,
                                          help_text="Obligatorio para los operadores.")
    activo = forms.BooleanField(label="Activo", required=False, initial=True)

    def __init__(self, *args, trabajadores=(), edicion: bool = False, **kwargs):
        super().__init__(*args, **kwargs)
        self.fields["trabajadorId"].choices = [("", "— Sin trabajador —")] + list(trabajadores)
        if edicion:
            del self.fields["username"]
            del self.fields["password"]
        else:
            del self.fields["activo"]


class ClaveForm(forms.Form):
    password = forms.CharField(label="Contraseña nueva", min_length=8, max_length=72, widget=forms.PasswordInput)


class PinForm(forms.Form):
    """PIN del operador para entrar a la terminal (docs/v2/backend.md, 4.2)."""
    pin = forms.RegexField(label="PIN nuevo (4 a 6 dígitos)", regex=r"^\d{4,6}$", max_length=6,
                           widget=forms.PasswordInput(attrs={"inputmode": "numeric", "autocomplete": "off"}))


class CorreccionForm(forms.Form):
    """Corrección de una jornada: entrada y salida reales y el motivo, que es obligatorio."""
    trabajador = forms.IntegerField(widget=forms.HiddenInput)
    entrada = forms.DateTimeField(label="Entrada", input_formats=["%Y-%m-%dT%H:%M"],
                                  widget=forms.DateTimeInput(attrs={"type": "datetime-local"}))
    salida = forms.DateTimeField(label="Salida", input_formats=["%Y-%m-%dT%H:%M"],
                                 widget=forms.DateTimeInput(attrs={"type": "datetime-local"}))
    motivo = forms.CharField(label="Motivo", max_length=200,
                             error_messages={"required": "Escribe el motivo de la corrección."})

package com.tecsup.grifo.movil.ui.componentes

import androidx.compose.ui.graphics.Color
import com.tecsup.grifo.movil.ui.theme.Accion
import com.tecsup.grifo.movil.ui.theme.AccionSobreSuave
import com.tecsup.grifo.movil.ui.theme.AccionSuave
import com.tecsup.grifo.movil.ui.theme.Aviso
import com.tecsup.grifo.movil.ui.theme.AvisoSuave
import com.tecsup.grifo.movil.ui.theme.Baja
import com.tecsup.grifo.movil.ui.theme.BajaSobreSuave
import com.tecsup.grifo.movil.ui.theme.BajaSuave
import com.tecsup.grifo.movil.ui.theme.Divisor
import com.tecsup.grifo.movil.ui.theme.Exito
import com.tecsup.grifo.movil.ui.theme.ExitoSobreSuave
import com.tecsup.grifo.movil.ui.theme.ExitoSuave
import com.tecsup.grifo.movil.ui.theme.Peligro
import com.tecsup.grifo.movil.ui.theme.PeligroSobreSuave
import com.tecsup.grifo.movil.ui.theme.PeligroSuave
import com.tecsup.grifo.movil.ui.theme.TextoSecundario

/** El significado de un color: nunca va solo, siempre con texto o flecha. */
enum class Tono(val texto: Color, val textoEnPastilla: Color, val fondoPastilla: Color) {
    NEUTRO(TextoSecundario, Color(0xFF1E293B), Divisor),
    ACCION(Accion, AccionSobreSuave, AccionSuave),
    EXITO(Exito, ExitoSobreSuave, ExitoSuave),
    AVISO(Aviso, Aviso, AvisoSuave),
    PELIGRO(Peligro, PeligroSobreSuave, PeligroSuave),
    BAJA(Baja, BajaSobreSuave, BajaSuave),
}

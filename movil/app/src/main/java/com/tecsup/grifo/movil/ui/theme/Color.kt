package com.tecsup.grifo.movil.ui.theme

import androidx.compose.ui.graphics.Color

// Colores de la app del dueño (prototipo docs/v2/prototipo/movil). Cada uno tiene nombre de uso.
// Texto sobre fondo claro con contraste de 4.5:1 o más.

/** Cabecera oscura, texto principal y título de las tarjetas. */
val Tinta = Color(0xFF0F172A)
/** Azul de acción: botones, enlaces y la sección elegida. */
val Accion = Color(0xFF1D4ED8)
val AccionSuave = Color(0xFFDBEAFE)
val AccionSobreSuave = Color(0xFF1E3A8A)
val Fondo = Color(0xFFEEF1F5)
val Tarjeta = Color(0xFFFFFFFF)
val BordeTarjeta = Color(0xFFCBD5E1)
val BordeControl = Color(0xFF64748B)
val TextoSecundario = Color(0xFF334155)
val TextoTenue = Color(0xFF475569)
val Divisor = Color(0xFFE2E8F0)
val SuperficieSuave = Color(0xFFF1F5F9)

/** Verde de "bien" y de subida, y su fondo suave. */
val Exito = Color(0xFF166534)
val ExitoSuave = Color(0xFFDCFCE7)
val ExitoSobreSuave = Color(0xFF14532D)

/** Ámbar de "algo que atender". Texto, fondo de la pastilla, fondo del aviso y su borde. */
val Aviso = Color(0xFF713F12)
val AvisoSuave = Color(0xFFFDE68A)
val AvisoFondo = Color(0xFFFEF3C7)
val AvisoBorde = Color(0xFFB45309)

/** Rojo de emergencia (bloqueo) y su fondo suave. */
val Peligro = Color(0xFFB91C1C)
val PeligroSuave = Color(0xFFFEE2E2)
val PeligroSobreSuave = Color(0xFF7F1D1D)

/** Naranja de bajada: se distingue del verde sin depender solo del color (siempre con ▼). */
val Baja = Color(0xFF9A3412)
val BajaSuave = Color(0xFFFED7AA)
val BajaSobreSuave = Color(0xFF7C2D12)

/** Sobre la cabecera oscura. */
val CabeceraControl = Color(0xFF1E293B)
val TextoSobreOscuro = Color(0xFFCBD5E1)
val TextoControlSobreOscuro = Color(0xFFE2E8F0)

/** Un color fijo por combustible, distinguible sin leyenda de color. */
val ColoresCombustible = listOf(Accion, Color(0xFFC2410C), TextoSecundario, Color(0xFF0F766E), Color(0xFF7E22CE), Color(0xFFCA8A04))

// Nombres anteriores: las pantallas aún sin rediseñar los usan hasta la Tarea 6.
val Azul = Accion
val AzulSuave = AccionSuave
val Texto = Tinta
val Suave = TextoTenue
val Gris = SuperficieSuave
val Borde = BordeTarjeta
val Verde = Exito
val VerdeSuave = ExitoSuave
val Rojo = Peligro
val RojoSuave = PeligroSuave
val Ambar = Aviso

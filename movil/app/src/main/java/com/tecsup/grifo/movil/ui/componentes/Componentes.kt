package com.tecsup.grifo.movil.ui.componentes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tecsup.grifo.movil.datos.remoto.dto.EstacionEnVivoDto
import com.tecsup.grifo.movil.ui.theme.Azul
import com.tecsup.grifo.movil.ui.theme.Borde
import com.tecsup.grifo.movil.ui.theme.Gris
import com.tecsup.grifo.movil.ui.theme.Rojo
import com.tecsup.grifo.movil.ui.theme.RojoSuave
import com.tecsup.grifo.movil.ui.theme.Suave
import com.tecsup.grifo.movil.ui.theme.Verde
import com.tecsup.grifo.movil.ui.theme.VerdeSuave

/** Etiqueta redondeada con punto opcional: "En vivo", "Bloqueada". */
@Composable
fun Pastilla(texto: String, fondo: Color, color: Color, conPunto: Boolean = true) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(fondo).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (conPunto) Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(texto, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Tarjeta gris con borde, la base de casi todo el prototipo. */
@Composable
fun Tarjeta(
    modifier: Modifier = Modifier,
    fondo: Color = Gris,
    borde: Color = Borde,
    alTocar: (() -> Unit)? = null,
    contenido: @Composable ColumnScope.() -> Unit,
) {
    val forma = RoundedCornerShape(14.dp)
    Column(
        modifier.clip(forma).background(fondo).border(1.dp, borde, forma)
            .let { if (alTocar != null) it.clickable(onClick = alTocar) else it }
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = contenido,
    )
}

@Composable
fun Punto(color: Color, tamano: Int = 8) {
    Box(Modifier.size(tamano.dp).clip(CircleShape).background(color))
}

@Composable
fun BarraDeNivel(porcentaje: Float, color: Color) {
    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)).background(Borde)) {
        Box(Modifier.fillMaxWidth(porcentaje.coerceIn(0f, 1f)).height(6.dp).clip(RoundedCornerShape(50)).background(color))
    }
}

/** Encabezado de la app: marca y quién inició sesión. */
@Composable
fun Encabezado(nombre: String, rol: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(Azul), contentAlignment = Alignment.Center) {
            Text("G", color = Color.White, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text("grifo", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text("CONTROL CENTRAL", color = Suave, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(nombre, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(Formato.rol(rol), color = Suave, fontSize = 12.sp)
        }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.size(38.dp).clip(CircleShape).background(Gris), contentAlignment = Alignment.Center) {
            Text(Formato.iniciales(nombre), fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
    }
}

/** Una estación en la lista "Mis estaciones": ingresos de hoy, islas activas y su alerta principal. */
@Composable
fun TarjetaEstacion(estacion: EstacionEnVivoDto, alTocar: () -> Unit) {
    val islasActivas = estacion.islas.count { it.activa && it.surtidoresOperativos > 0 }
    val alerta = estacion.alertas.firstOrNull()
    Tarjeta(Modifier.fillMaxWidth(), borde = if (estacion.bloqueada) Rojo else Borde, alTocar = alTocar) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(estacion.nombre, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Spacer(Modifier.width(6.dp))
            Text(estacion.codigo, color = Suave, fontSize = 12.sp, modifier = Modifier.weight(1f))
            if (estacion.bloqueada) Pastilla("Bloqueada", RojoSuave, Rojo) else Pastilla("En vivo", VerdeSuave, Verde)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Formato.soles(estacion.hoy.total), fontWeight = FontWeight.Bold, fontSize = 24.sp, modifier = Modifier.weight(1f))
            Text("$islasActivas / ${estacion.islas.size} islas activas", color = Suave, fontSize = 13.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (alerta != null) Icons.Filled.Warning else Icons.Filled.CheckCircle, null,
                tint = if (alerta != null) Rojo else Verde, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
            Text(alerta ?: "Sin alertas", color = if (alerta != null) Rojo else Suave, fontSize = 13.sp,
                modifier = Modifier.weight(1f), maxLines = 1)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Suave)
        }
    }
}

@Composable
fun AvisoDeError(texto: String, alReintentar: () -> Unit) {
    Tarjeta(Modifier.fillMaxWidth(), fondo = RojoSuave, borde = RojoSuave) {
        Text(texto, color = Rojo, style = MaterialTheme.typography.bodyMedium)
        Text("Reintentar", color = Azul, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = alReintentar))
    }
}
